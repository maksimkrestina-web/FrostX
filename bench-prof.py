"""prof.py <recording.jfr> <log> [scenes...]: where the render thread spends its time in each scene, as a pruned call tree.
Reads the recording as a stream: a long one does not fit into memory."""
import re, subprocess, sys, os, datetime
from collections import Counter
jfr, log = sys.argv[1], sys.argv[2]
want = sys.argv[3:]
scenes = {}
for l in open(log, errors='replace'):
    m = re.search(r'\[Bench\] (\w+)\s+frame .* from (\d+) to (\d+)', l)
    if m: scenes[m[1]] = (int(m[2]), int(m[3]))
UNITS = {'bytes': 1, 'byte': 1, 'kB': 1e3, 'MB': 1e6, 'GB': 1e9, 'ns': 1e-6, 'us': 1e-3, 'μs': 1e-3, 'ms': 1, 's': 1e3, 'm': 6e4}
def amount(s):
    m = re.match(r'([\d.,]+) (\S+)', s)
    return float(m[1].replace(',', '')) * UNITS.get(m[2], 1) if m else 0
names = {}
def frame(l):
    # net.minecraft.client.Foo$Bar.method(Type, Type) line: 12
    k = l.split('(', 1)[0].strip()
    r = names.get(k)
    if r is None:
        p = k.split('.'); r = names[k] = sys.intern('.'.join(p[-2:]) if len(p) > 1 else k)
    return r
def events(kinds, depth=90):
    p = subprocess.Popen(['jfr', 'print', '--stack-depth', str(depth), '--events', ','.join('jdk.' + k for k in kinds), jfr], stdout=subprocess.PIPE, stderr=subprocess.DEVNULL, text=True, errors='replace', env={**os.environ, 'TZ': 'UTC', 'JAVA_TOOL_OPTIONS': ''})
    e = None; stack = False
    for l in p.stdout:
        s = l.strip()
        if stack:
            if s == ']': stack = False
            elif s != '...': e['frames'].append(frame(s))
            continue
        if s.startswith('jdk.') and s.endswith('{'): e = {'kind': s[4:-2], 'frames': []}
        elif e is None: continue
        elif s == '}': yield e; e = None
        elif s.startswith('stackTrace = ['): stack = True
        elif ' = ' in s: k, v = s.split(' = ', 1); e[k] = v
def ms(s):
    m = re.match(r'(\d+):(\d+):([\d.]+) \((\d+)-(\d+)-(\d+)\)', s)
    d = datetime.datetime(int(m[4]), int(m[5]), int(m[6]), tzinfo=datetime.timezone.utc).timestamp()
    return (d + int(m[1]) * 3600 + int(m[2]) * 60 + float(m[3])) * 1000
def thread(s):
    m = re.match(r'"([^"]*)"', s or ''); return m[1] if m else '?'
def scene(t):
    for n, (a, b) in scenes.items():
        if a <= t <= b: return n
def is_build(fr): return any('SectionCompiler' in f or 'ChunkBuilder' in f or 'LevelHost' in f or 'Packer' in f or 'Builders' in f or 'Mesher' in f for f in fr)
BUILD = ('SectionCompiler', 'LevelHost', 'ChunkBuilder', 'Builders')
data = {n: Counter() for n in scenes}; work = Counter(); threads = Counter(); n = 0
for e in events(['ExecutionSample', 'NativeMethodSample']):
    w = 2 if e['kind'].startswith('Native') else 1
    t = thread(e.get('sampledThread')); threads[t] += w
    if t in ('main', 'Render thread'):
        k = scene(ms(e['startTime']))
        if k: data[k][tuple(e['frames'][::-1])] += w; n += w
    elif t.startswith('Nitrogenium') or t.startswith('Worker-') or t.startswith('Chunk Render'):
        fr = e['frames'][::-1]
        if is_build(fr):
            i = next((i for i, f in enumerate(fr) if any(b in f for b in BUILD)), 0)
            work[tuple(fr[i:])] += w
print('samples', n, 'scenes', list(scenes)); print('threads', threads.most_common(14))
def short(n):
    return n if len(n) < 90 else n[:87] + '...'
total = 1
def show(node, depth):
    for f, (w, kids) in sorted(node.items(), key=lambda x: -x[1][0]):
        if w * 100 < total * 0.8: continue
        # one way in, one way out: only the interesting end of the chain
        while len(kids) >= 1:
            best = max(kids.items(), key=lambda x: x[1][0])
            if best[1][0] < w * 0.985: break
            f, (w, kids) = best[0], best[1]
        print(f'{w*100/total:5.1f}% ' + '  ' * depth + short(f))
        if depth < 16: show(kids, depth + 1)
def tree(name, stacks, most):
    global total
    total = sum(stacks.values())
    if not total: return
    print(f'\n######## {name}: {total} samples')
    root = {}; leaf = Counter()
    for fr, w in stacks.items():
        node = root; leaf[fr[-1] if fr else '?'] += w
        for f in fr:
            e = node.setdefault(f, [0, {}]); e[0] += w; node = e[1]
    show(root, 0)
    print('-- self')
    for f, w in leaf.most_common(most): print(f'{w*100/total:5.1f}%  {short(f)}')
for name in scenes:
    if not want or name in want: tree(name, data[name], 28)
# the game tick and what other threads sent to the render thread, over all scenes and in the flight
for title, names_ in (('the tick, every scene but the flight', [s for s in scenes if s != 'fly']), ('the tick in the flight', ['fly'])):
    t = Counter()
    for n_ in names_:
        for fr, w in data.get(n_, {}).items():
            i = next((i for i, f in enumerate(fr) if f in ('Minecraft.tick', 'BlockableEventLoop.runAllTasks', 'PacketProcessor.processQueuedPackets')), None)
            if i is not None: t[fr[i:]] += w
    tree(title, t, 30)
tree('building chunks', work, 40)
print('\nwaits of the render thread')
c = {n: Counter() for n in scenes}; k = {n: Counter() for n in scenes}
for e in events(['ThreadPark', 'ThreadSleep', 'JavaMonitorWait', 'JavaMonitorEnter', 'SocketRead'], 12):
    if thread(e.get('eventThread')) not in ('main', 'Render thread'): continue
    s = scene(ms(e['startTime']))
    if not s: continue
    key = e['kind'] + ' ' + ' < '.join(short(x) for x in e['frames'][:9]); c[s][key] += amount(e.get('duration', '')); k[s][key] += 1
for s in scenes:
    for key, d in c[s].most_common(4): print(f'{s}: {d:.0f} ms in {k[s][key]}x {key}')
print('\nallocations of the render thread')
kinds = {n: Counter() for n in scenes}; where = {n: Counter() for n in scenes}
for e in events(['ObjectAllocationSample'], 8):
    if thread(e.get('eventThread')) not in ('main', 'Render thread'): continue
    s = scene(ms(e['startTime']))
    if not s: continue
    b = amount(e.get('weight', '')); kinds[s][e.get('objectClass', '?').split(' ')[0].split('.')[-1]] += b
    where[s][' < '.join(short(x) for x in e['frames'][:4])] += b
for s, (a, b) in scenes.items():
    t = sum(kinds[s].values())
    if not t: continue
    print(f'{s}: {t/1e6/((b-a)/1000):.0f} MB/s; ' + ', '.join(f'{x} {n*100/t:.0f}%' for x, n in kinds[s].most_common(9)))
    for x, n in where[s].most_common(8): print(f'    {n*100/t:4.1f}% {x}')
