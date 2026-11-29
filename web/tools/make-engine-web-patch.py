#!/usr/bin/env python3
"""Writes web/engine-web.patch: what the browser build changed in src/engine/ (a submodule, never committed to), as a diff of each
file against a snapshot taken before the change.
  python web/tools/make-engine-web-patch.py <snapshot folder, same layout as src/engine>"""
import os
import subprocess
import sys

base = sys.argv[1]
root = os.path.abspath(os.path.join(os.path.dirname(os.path.abspath(__file__)), '..', '..'))
engine = os.path.join(root, 'src', 'engine')
out = []
for d, _, names in os.walk(base):
    for n in sorted(names):
        before = os.path.join(d, n)
        rel = os.path.relpath(before, base).replace(os.sep, '/')
        after = os.path.join(engine, rel)
        r = subprocess.run(['git', 'diff', '--no-index', '--no-color', '--', before, after], capture_output=True, text=True, encoding='utf-8')
        if not r.stdout.strip():
            continue
        lines = []
        for line in r.stdout.split('\n'):
            if line.startswith('diff --git'):
                line = 'diff --git a/%s b/%s' % (rel, rel)
            elif line.startswith('--- '):
                line = '--- a/%s' % rel
            elif line.startswith('+++ '):
                line = '+++ b/%s' % rel
            lines.append(line)
        out.append('\n'.join(lines))
        print(rel)
header = ('flipendo: browser (Emscripten) port of the engine: CMake branches, the ES 3.0 GL path, a silent audio device, the '
          'executable path. Applies on top of the other patches; fold into the owners in routes.txt when refreshing.\n\n')
with open(os.path.join(root, 'web', 'engine-web.patch'), 'w', encoding='utf-8', newline='\n') as f:
    f.write(header + '\n'.join(out))
