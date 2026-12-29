#!/usr/bin/env python3
# SPDX-FileCopyrightText: Copyright 2026 Egg NS Reborn contributors
# SPDX-License-Identifier: GPL-3.0-or-later
"""Adds vertex shaders to the translator's self-test (make_xlate_selftest.sh): DroidPlay's tests make none, and the translator
runs SHA-256 on every vertex shader (its instance check), which is what failed on Android with .NET's crypto. Each pixel and
geometry test shader becomes a vertex shader (the shader-type field of its header set to 1); those the reference translator
(REF, dmsh_xlate.dll under dotnet) translates go in. Usage: xlate_selftest_vs.py <selftest.json>"""
import hashlib, json, os, subprocess, sys, tempfile
from pathlib import Path

p = sys.argv[1]
fx = json.load(open(p))
seen, made = set(), []
for c in fx['calls']:
    for j in c['jobs']:
        if j['stage'] not in ('gs', 'ps') or c['rc'] != 0:
            continue
        code = bytearray(bytes.fromhex(fx['inputs'][j['code'][1:]]))
        w0 = int.from_bytes(code[0:4], 'little')
        code[0:4] = ((w0 & ~(0xf << 10)) | (1 << 10)).to_bytes(4, 'little')   # SPH word 0, bits 10-13: shader type, 1 = vertex
        h = hashlib.sha256(code).hexdigest()[:16]
        if h in seen:
            continue
        seen.add(h)
        job = {k: v for k, v in j.items() if k not in ('geometry_topology', 'reduced')}
        job.update(key='vs' + h[:6], stage='vs', code='@' + h)
        made.append((h, bytes(code), job))
added = 0
with tempfile.TemporaryDirectory() as t:
    t = Path(t)
    for h, code, job in made:
        (t / f'{h}.bin').write_bytes(code)
        d = t / h; d.mkdir()
        (d / 'jobs.json').write_text(json.dumps([dict(job, code=str(t / f'{h}.bin'))]))
        r = subprocess.run(['dotnet', os.environ['REF'], str(d / 'jobs.json'), str(d / 'out')], capture_output=True, text=True)
        outs = {q.name: hashlib.sha256(q.read_bytes()).hexdigest() for q in sorted((d / 'out').iterdir())} if (d / 'out').is_dir() else {}
        if r.returncode == 0 and any(n.endswith('.spv') for n in outs):
            fx['inputs'][h] = code.hex()
            fx['calls'].append({'jobs': [job], 'rc': 0, 'outputs': outs})
            added += 1
json.dump(fx, open(p, 'w'), separators=(',', ':'))
print(f'{added} vertex shaders added')
