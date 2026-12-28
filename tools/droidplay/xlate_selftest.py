#!/usr/bin/env python3
# SPDX-FileCopyrightText: Copyright 2026 Egg NS Reborn contributors
# SPDX-License-Identifier: GPL-3.0-or-later
"""Runs the shader translator's self-test (xlate_selftest.json) with a translator, as Egg NS does on the phone (DroidPlayXlate.kt):
each recorded call's input files written out, its jobs pointed at them, the translator run, and the SHA-256 of each file it writes
compared with the reference's. Usage: xlate_selftest.py <translator> [selftest.json]"""
import hashlib, json, subprocess, sys, tempfile
from pathlib import Path

xl = sys.argv[1]
fx = json.load(open(sys.argv[2] if len(sys.argv) > 2 else Path(__file__).resolve().parents[2] / 'src/android/droidplay/src/main/assets/droidplay/xlate_selftest.json'))
sha = subprocess.run([xl, '--source-sha'], capture_output=True, text=True).stdout.strip()
print(f'source-sha {sha}, expected {fx["source_sha"]}')
bad = 0; files = 0
with tempfile.TemporaryDirectory() as t:
    t = Path(t)
    for h, data in fx['inputs'].items(): (t / f'{h}.bin').write_bytes(bytes.fromhex(data))
    def fix(v):
        if isinstance(v, str) and v.startswith('@'): return str(t / f'{v[1:]}.bin')
        if isinstance(v, dict): return {k: fix(x) for k, x in v.items()}
        if isinstance(v, list): return [fix(x) for x in v]
        return v
    for i, call in enumerate(fx['calls']):
        d = t / f'call{i}'; d.mkdir()
        (d / 'jobs.json').write_text(json.dumps(fix(call['jobs'])))
        r = subprocess.run([xl, str(d / 'jobs.json'), str(d / 'out')], capture_output=True, text=True)
        got = {p.name: hashlib.sha256(p.read_bytes()).hexdigest() for p in sorted((d / 'out').iterdir())} if (d / 'out').is_dir() else {}
        files += len(call['outputs'])
        if r.returncode != call['rc'] or got != call['outputs']:
            bad += 1; print(f'call {i}: exit {r.returncode} (expected {call["rc"]}), files differ: {sorted(set(got.items()) ^ set(call["outputs"].items()))[:4]}')
print(f'{len(fx["calls"])} calls, {files} files: {"all match" if not bad and sha == fx["source_sha"] else f"{bad} calls differ"}')
sys.exit(1 if bad or sha != fx['source_sha'] else 0)
