import re,sys
t=open(sys.argv[1],errors='replace').read()
p=[(m[1],float(m[2])) for m in re.finditer(r'GC\(\d+\) (Pause [^\n]*?) \d+M->\d+M\(\d+M\) ([\d.]+)ms',t)]
z=[float(m) for m in re.findall(r'Pause (?:Mark Start|Mark End|Relocate Start)[^\n]*? ([\d.]+)ms',t)]
v=sorted(x for _,x in p)
if v:
    n=len(v); print(f'pauses {n} total {sum(v):.0f} mean {sum(v)/n:.1f} p50 {v[n//2]:.1f} p90 {v[int(n*.9)]:.1f} max {v[-1]:.1f} over20 {sum(x>20 for x in v)}')
    from collections import Counter
    print(Counter(re.sub(r'\(G1.*?\)','',k).strip() for k,_ in p).most_common(6))
if z: z.sort(); print(f'zgc phases {len(z)} total {sum(z):.1f} max {z[-1]:.2f}; stalls {t.count("Allocation Stall")}')
print('uptime',re.findall(r'\[([\d.]+)s\]',t)[-1])
