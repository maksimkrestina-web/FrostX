"""Summarise a JFR recording: allocation and CPU hot spots per thread group."""
import json, re, subprocess, sys
from collections import Counter, defaultdict

path = sys.argv[1]

def events(kind):
    out = subprocess.run(["jfr", "print", "--json", "--stack-depth", "12", "--events", kind, path],
                         capture_output=True, text=True, check=True).stdout
    return json.loads(out)["recording"]["events"]

def group(name):
    return re.sub(r"[-#\s]*\d+$", "", name or "?")

def frames(ev):
    st = ev["values"].get("stackTrace") or {}
    res = []
    for f in st.get("frames", []):
        m = f["method"]
        cls = m["type"]["name"]
        res.append(f'{cls}.{m["name"]}')
    return res

SKIP = re.compile(r"^(java\.|jdk\.|sun\.|it\.unimi|com\.google|org\.lwjgl|io\.netty)")

def first_interesting(fr):
    for f in fr:
        if not SKIP.match(f):
            return f
    return fr[0] if fr else "?"

alloc_by_thread = Counter()
alloc_sites = defaultdict(Counter)
# render thread: whole call chains, so an allocation can be traced to the code that causes it
main_stacks = Counter()
alloc_types = defaultdict(Counter)
for ev in events("jdk.ObjectAllocationSample"):
    v = ev["values"]
    t = group((v.get("eventThread") or {}).get("javaName"))
    w = v.get("weight", 0)
    alloc_by_thread[t] += w
    fr = frames(ev)
    site = first_interesting(fr)
    caller = next((f for f in fr if not SKIP.match(f) and f != site), "")
    alloc_sites[t][site + "  <-  " + caller] += w
    alloc_types[t][(v.get("objectClass") or {}).get("name", "?")] += w
    if t == "main":
        chain = [f for f in fr if not SKIP.match(f)][:8]
        main_stacks["\n      <- ".join(chain)] += w

cpu_by_thread = Counter()
cpu_sites = defaultdict(Counter)
for ev in events("jdk.ExecutionSample"):
    v = ev["values"]
    t = group((v.get("sampledThread") or {}).get("javaName"))
    cpu_by_thread[t] += 1
    fr = frames(ev)
    if fr:
        cpu_sites[t][fr[0]] += 1
        cpu_sites[t]["  [first game frame] " + first_interesting(fr)] += 1

print("== allocation by thread (MB, sampled weight)")
for t, w in alloc_by_thread.most_common(8):
    print(f"{w/1048576:10.1f}  {t}")
for t in [t for t, _ in alloc_by_thread.most_common(4)]:
    if t not in alloc_sites:
        continue
    print(f"\n== allocation sites: {t}")
    for s, w in alloc_sites[t].most_common(25):
        print(f"{w/1048576:9.1f} MB  {s}")
    print(f"-- types: {t}")
    for s, w in alloc_types[t].most_common(12):
        print(f"{w/1048576:9.1f} MB  {s}")
print("\n== render thread allocation stacks (top 15, 8 game frames)")
for s_, w in main_stacks.most_common(15):
    print(f"{w/1048576:9.1f} MB  {s_}")
print("\n== CPU samples by thread")
for t, n in cpu_by_thread.most_common(8):
    print(f"{n:8d}  {t}")
for t in [t for t, _ in cpu_by_thread.most_common(3)]:
    if t not in cpu_sites:
        continue
    print(f"\n== CPU top frames: {t}")
    for s, n in cpu_sites[t].most_common(35):
        print(f"{n:7d}  {s}")
