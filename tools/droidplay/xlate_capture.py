#!/usr/bin/env python3
# SPDX-FileCopyrightText: Copyright 2026 Egg NS Reborn contributors
# SPDX-License-Identifier: GPL-3.0-or-later
# DMSH_TEST_XLATE stand-in for make_xlate_selftest.sh (REF: the reference dmsh_xlate.dll, CAP: the record file).
import hashlib, json, os, subprocess, sys
from pathlib import Path
jobs_p, out = sys.argv[1], Path(sys.argv[2])
before = {q.name: q.stat().st_mtime_ns for q in out.iterdir()} if out.is_dir() else {}
r = subprocess.run(['dotnet', os.environ['REF'], jobs_p, str(out)], capture_output=True, text=True)
jobs = json.loads(Path(jobs_p).read_text())
inputs = {}
def rel(v):
    if isinstance(v, str) and os.path.isabs(v) and os.path.isfile(v):
        data = Path(v).read_bytes(); h = hashlib.sha256(data).hexdigest()[:16]; inputs[h] = data.hex(); return '@' + h
    if isinstance(v, dict): return {k: rel(x) for k, x in v.items()}
    if isinstance(v, list): return [rel(x) for x in v]
    return v
pj = rel(jobs)
outs = {}
for p in sorted(out.iterdir()):
    if p.is_file() and before.get(p.name) != p.stat().st_mtime_ns:   # what the translator wrote (the tests keep inputs in the same folder)
        outs[p.name] = hashlib.sha256(p.read_bytes()).hexdigest()
with open(os.environ['CAP'], 'a') as f:
    f.write(json.dumps({'jobs': pj, 'inputs': inputs, 'rc': r.returncode, 'outputs': outs}) + '\n')
sys.stdout.write(r.stdout); sys.stderr.write(r.stderr); sys.exit(r.returncode)
