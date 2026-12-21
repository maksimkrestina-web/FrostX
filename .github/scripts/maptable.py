"""Joins a Yarn and a Mojang tiny v2 file on intermediary names and prints a member table:
C <yarnClass> <mojClass>
M <mojOwner> <yarnName> <mojDesc> <mojName>
F <mojOwner> <yarnName> <mojDesc> <mojName>
"""
import sys


def load(path):
    classes, members = {}, {}
    with open(path) as fh:
        header = fh.readline().rstrip('\n').split('\t')
        ns = header[3:]
        cur = None
        for line in fh:
            parts = line.rstrip('\n').split('\t')
            if parts[0] == 'c':
                names = parts[1:]
                cur = dict(zip(ns, names))
                classes[cur['intermediary']] = cur
            elif len(parts) > 1 and parts[0] == '' and parts[1] in ('m', 'f') and cur is not None:
                kind, desc, names = parts[1], parts[2], parts[3:]
                d = dict(zip(ns, names))
                d['desc0'] = desc
                d['ns0'] = ns[0]
                members[(kind, cur['intermediary'], d['intermediary'])] = d
    return ns, classes, members


def remap_desc(desc, cmap):
    out, i = [], 0
    while i < len(desc):
        c = desc[i]
        if c == 'L':
            j = desc.index(';', i)
            name = desc[i + 1:j]
            out.append('L' + cmap.get(name, name) + ';')
            i = j + 1
        else:
            out.append(c)
            i += 1
    return ''.join(out)


yarn_ns, ycls, ymem = load(sys.argv[1])
moj_ns, mcls, mmem = load(sys.argv[2])
moj_named = 'named' if 'named' in moj_ns else moj_ns[-1]

# class maps from the first namespace of the mojang file to its named namespace
first = moj_ns[0]
cmap = {v[first]: v.get(moj_named, v[first]) for v in mcls.values()}
for inter, y in ycls.items():
    m = mcls.get(inter)
    if m:
        print('C', y['named'], m.get(moj_named, inter))
for key, y in ymem.items():
    m = mmem.get(key)
    if not m:
        continue
    owner = mcls.get(key[1], {}).get(moj_named, key[1])
    desc = remap_desc(m['desc0'], cmap) if m['ns0'] != moj_named else m['desc0']
    print('M' if key[0] == 'm' else 'F', owner, y.get('named', ''), desc, m.get(moj_named, ''))
