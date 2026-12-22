#!/usr/bin/env python3
"""One source tree for every Minecraft version.

    common/                 the whole mod for Minecraft 1.21.11
    versions/<mc>/          what is different for another version:
        layer.json            parent version, rename rules, files it does not have
        patches/<path>.patch  small differences against the parent
        files/<path>          files of its own (new ones, or too different for a patch)

A version is its parent + rename rules + patches + own files. The rules turn the parent's code into
this version's code ("GuiGraphics" -> "GuiGraphicsExtractor"), so a change in common/ reaches every
version without being written again.

    python3 tools/mc.py list              versions, newest rules last
    python3 tools/mc.py assemble 26.2     full Gradle project in build/mc/26.2  (all: every version)
    python3 tools/mc.py save 26.2         after editing build/mc/26.2: write the differences back
    python3 tools/mc.py refresh           after editing common/: patches written anew
    python3 tools/mc.py rule 26.2 'a' 'b'  new rename rule (regular expression) for 26.2 and up
    python3 tools/mc.py overrides         files a version replaces whole (edit those by hand)
    python3 tools/mc.py check             every version assembles, and save would change nothing

Needs only Python 3.8+. Then: cd build/mc/26.2 && ./gradlew build
"""
import difflib
import json
import os
import re
import shutil
import sys

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
BASE = '1.21.11'
OUT = os.path.join(ROOT, 'build', 'mc')
# never part of the sources of an assembled project
SKIP_DIRS = {'build', '.gradle', '.git', '.idea', '.vscode', 'run', 'bin', '__pycache__'}
CONTEXT = 3
HUNK = re.compile(r'^@@ -(\d+)(?:,(\d+))? \+(\d+)(?:,(\d+))? @@')


def read_tree(root):
    out = {}
    for d, dirs, files in os.walk(root):
        dirs[:] = sorted(x for x in dirs if x not in SKIP_DIRS)
        for f in files:
            p = os.path.join(d, f)
            with open(p, 'rb') as h:
                out[os.path.relpath(p, root).replace(os.sep, '/')] = h.read()
    return out


def text(data):
    try:
        s = data.decode('utf-8')
    except UnicodeDecodeError:
        return None
    return None if '\0' in s else s


def write(path, data):
    os.makedirs(os.path.dirname(path), exist_ok=True)
    with open(path, 'wb') as h:
        h.write(data)


# ---------------------------------------------------------------- patches

def make_patch(a, b):
    """Unified diff without line-number noise in the header; '\\ No newline' is not needed (kept as text)."""
    la, lb = a.split('\n'), b.split('\n')
    lines = list(difflib.unified_diff(la, lb, 'a', 'b', n=CONTEXT, lineterm=''))[2:]
    return '\n'.join(lines) + '\n'


def parse_patch(patch):
    hunks, cur = [], None
    for line in patch[:-1].split('\n'):
        m = HUNK.match(line)
        if m:
            cur = (int(m.group(1)), [])
            hunks.append(cur)
        else:
            cur[1].append((line[:1] or ' ', line[1:]))
    return hunks


def locate(lines, old, want, after):
    """Index of the block closest to where it is expected, or -1."""
    n, best = len(old), -1
    for i in range(after, len(lines) - n + 1):
        if lines[i:i + n] == old and (best < 0 or abs(i - want) < abs(best - want)):
            best = i
    return best


def pieces(start, body):
    """One hunk cut into its single changes, each with at most one line of context on either side."""
    out, line, i = [], start, 0
    while i < len(body):
        if body[i][0] == ' ':
            line += 1
            i += 1
            continue
        j = i
        while j < len(body) and body[j][0] != ' ':
            j += 1
        lead = body[i - 1:i] if i > 0 else []
        out.append((line - len(lead), lead + body[i:j] + body[j:j + 1]))
        line += sum(1 for k, _ in body[i:j] if k == '-')
        i = j
    return out


def place(lines, start, body, done, shift, fuzz_limit):
    """Applies one change in place; returns (end of the change, new shift) or None."""
    # like patch(1): when the surroundings changed, try again with less context
    for fuzz in range(fuzz_limit):
        b, cut = list(body), 0
        for _ in range(fuzz):
            if b and b[0][0] == ' ':
                b.pop(0)
                cut += 1
            if b and b[-1][0] == ' ':
                b.pop()
        old = [t for k, t in b if k in ' -']
        new = [t for k, t in b if k in ' +']
        if not old:
            return None
        i = locate(lines, old, start - 1 + cut + shift, done)
        if i >= 0:
            lines[i:i + len(old)] = new
            return i + len(new) - sum(1 for _ in takewhile_context(b)), i - (start - 1 + cut) + len(new) - len(old)
    return None


def apply_patch(source, patch, name):
    lines, done, shift = source.split('\n'), 0, 0
    for start, body in parse_patch(patch):
        r = place(lines, start, body, done, shift, CONTEXT)
        if r:
            done, shift = r
            continue
        # the parent changed between two changes of one hunk: put them in one by one
        for at, piece in pieces(start, body):
            r = place(lines, at, piece, done, shift, 2)
            if not r:
                shown = '\n'.join(k + t for k, t in piece)
                raise SystemExit(f'{name}: a change no longer fits, look at it by hand:\n{shown}')
            done, shift = r
    return '\n'.join(lines)


def takewhile_context(body):
    for k, _ in reversed(body):
        if k != ' ':
            return
        yield k


# ---------------------------------------------------------------- layers

def versions():
    names = [BASE] + [d for d in os.listdir(os.path.join(ROOT, 'versions'))
                      if os.path.isfile(os.path.join(ROOT, 'versions', d, 'layer.json'))]
    return sorted(names, key=lambda v: [int(x) for x in v.split('.')])


def layer(v):
    with open(os.path.join(ROOT, 'versions', v, 'layer.json'), encoding='utf-8') as h:
        return json.load(h)


def rename(tree, rules):
    compiled = [(re.compile(a, re.MULTILINE), b) for a, b in rules]
    out = {}
    for path, data in tree.items():
        if path.endswith('.java') and compiled:
            s = data.decode('utf-8')
            for a, b in compiled:
                s = a.sub(b, s)
            data = s.encode('utf-8')
        out[path] = data
    return out


CACHE = {}


def tree(v):
    """All files of a version: path -> bytes."""
    if v in CACHE:
        return CACHE[v]
    if v == BASE:
        out = read_tree(os.path.join(ROOT, 'common'))
    else:
        info, home = layer(v), os.path.join(ROOT, 'versions', v)
        out = rename(tree(info['parent']), info['rules'])
        for path in info['without']:
            out.pop(path, None)
        for path, data in read_tree(os.path.join(home, 'patches')).items():
            target = path[:-len('.patch')]
            if target not in out:
                raise SystemExit(f'{v}: patch for a file its parent does not have: {target}')
            out[target] = apply_patch(out[target].decode('utf-8'), data.decode('utf-8'), f'{v}: {target}').encode('utf-8')
        out.update(read_tree(os.path.join(home, 'files')))
    CACHE[v] = out
    return out


def assemble(v, dest=None):
    dest = dest or os.path.join(OUT, v)
    files = dict(tree(v))
    with open(os.path.join(ROOT, 'LICENSE'), 'rb') as h:
        files['LICENSE'] = h.read()
    if os.path.isdir(dest):
        for path in read_tree(dest):
            if path not in files:
                os.remove(os.path.join(dest, path))
    for path, data in files.items():
        p = os.path.join(dest, path)
        # unchanged files keep their time stamp: Gradle builds only what is new
        if os.path.isfile(p):
            with open(p, 'rb') as h:
                if h.read() == data:
                    continue
        write(p, data)
    os.chmod(os.path.join(dest, 'gradlew'), 0o755)
    return dest


def difference(v, want):
    """What versions/<v> must hold so that the version becomes exactly ``want``."""
    info = layer(v)
    have = rename(tree(info['parent']), info['rules'])
    patches, own = {}, {}
    for path, data in want.items():
        if have.get(path) == data:
            continue
        a, b = text(have[path]) if path in have else None, text(data)
        if a is not None and b is not None:
            patch = make_patch(a, b)
            # a patch lets later changes of the parent through, a copy hides them: a copy only as the last resort
            if len(patch) < len(b) * 1.2:
                patches[path + '.patch'] = patch.encode('utf-8')
                continue
        own[path] = data
    return patches, own, sorted(p for p in have if p not in want)


def save(v, source=None):
    want = read_tree(source or os.path.join(OUT, v))
    want.pop('LICENSE', None)
    if v == BASE:
        home = os.path.join(ROOT, 'common')
        for path in read_tree(home):
            if path not in want:
                os.remove(os.path.join(home, path))
        for path, data in want.items():
            write(os.path.join(home, path), data)
    else:
        patches, own, without = difference(v, want)
        home, info = os.path.join(ROOT, 'versions', v), layer(v)
        for name, content in (('patches', patches), ('files', own)):
            shutil.rmtree(os.path.join(home, name), ignore_errors=True)
            for path, data in content.items():
                write(os.path.join(home, name, path), data)
        info['without'] = without
        with open(os.path.join(home, 'layer.json'), 'w', encoding='utf-8', newline='\n') as h:
            json.dump(info, h, indent='\t', ensure_ascii=False)
            h.write('\n')
        print(f'{v}: {len(patches)} patches, {len(own)} own files, {len(without)} files less than {info["parent"]}')
    CACHE.clear()


def overrides(v):
    """Own files that replace one of the parent: changes made in the parent do not reach them."""
    parent = tree(layer(v)['parent'])
    return sorted(p for p in read_tree(os.path.join(ROOT, 'versions', v, 'files')) if p in parent)


def check():
    bad = 0
    for v in versions():
        files = tree(v)
        if v != BASE:
            home = os.path.join(ROOT, 'versions', v)
            patches, own, without = difference(v, files)
            stale = patches != read_tree(os.path.join(home, 'patches')) or own != read_tree(os.path.join(home, 'files')) \
                or without != layer(v)['without']
            if stale:
                print(f'{v}: patches fit but are out of date (tools/mc.py refresh)')
            bad += stale
        print(f'{v}: {len(files)} files')
    return bad


def add_rule(v, pattern, replacement):
    """A new rename rule: applied to this version and the ones built on it, patches written anew."""
    trees = {x: tree(x) for x in versions()}

    def based_on(x):
        while x != BASE:
            if x == v:
                return True
            x = layer(x)['parent']
        return False
    for x in trees:
        if based_on(x):
            trees[x] = rename(trees[x], [[pattern, replacement]])
    info = layer(v)
    info['rules'].append([pattern, replacement])
    with open(os.path.join(ROOT, 'versions', v, 'layer.json'), 'w', encoding='utf-8', newline='\n') as h:
        json.dump(info, h, indent='\t', ensure_ascii=False)
    refresh(trees)


def refresh(trees=None):
    """Writes every patch anew against the current parents (after a change in common/)."""
    trees = trees or {v: tree(v) for v in versions()}
    CACHE.clear()
    CACHE.update(trees)  # parents as they shall be, whatever is on disk right now
    for v in versions():
        if v == BASE:
            continue
        tmp = dict(trees[v])
        patches, own, without = difference(v, tmp)
        home, info = os.path.join(ROOT, 'versions', v), layer(v)
        for name, content in (('patches', patches), ('files', own)):
            shutil.rmtree(os.path.join(home, name), ignore_errors=True)
            for path, data in content.items():
                write(os.path.join(home, name, path), data)
        info['without'] = without
        with open(os.path.join(home, 'layer.json'), 'w', encoding='utf-8', newline='\n') as h:
            json.dump(info, h, indent='\t', ensure_ascii=False)
            h.write('\n')
        print(f'{v}: {len(patches)} patches, {len(own)} own files')


def main(args):
    if not args:
        raise SystemExit(__doc__)
    cmd, rest = args[0], args[1:]
    if cmd == 'list':
        print('\n'.join(versions()))
    elif cmd == 'assemble':
        for v in versions() if rest[0] == 'all' else [rest[0]]:
            print(assemble(v, rest[1] if len(rest) > 1 else None))
    elif cmd == 'save':
        save(rest[0], rest[1] if len(rest) > 1 else None)
    elif cmd == 'refresh':
        refresh()
    elif cmd == 'rule':
        add_rule(rest[0], rest[1], rest[2])
    elif cmd == 'overrides':
        for v in versions():
            for p in overrides(v) if v != BASE else []:
                print(v, p)
    elif cmd == 'check':
        sys.exit(1 if check() else 0)
    else:
        raise SystemExit(__doc__)


if __name__ == '__main__':
    main(sys.argv[1:])
