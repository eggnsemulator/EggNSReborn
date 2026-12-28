#!/usr/bin/env python3
# SPDX-FileCopyrightText: Copyright 2026 Egg NS Reborn contributors
# SPDX-License-Identifier: GPL-3.0-or-later
"""Stands in for DroidPlay's shader translator (dmsh_xlate: `<translator> <jobs.json> <out dir>`) while its tests run, to check a
native build of it against the one DroidPlay uses. Each call runs the reference translator (XLATE_REF, a command: DroidPlay's
prebuilt dmsh_xlate.dll under dotnet) and the candidate (XLATE_NEW, the NativeAOT build) on the same jobs into folders of their
own, compares every file they write and what they print, then gives the caller the candidate's files and output. A difference is
recorded in XLATE_REPORT (one JSON line per call) and fails the call, so the test that made the jobs fails too.

Usage: XLATE_REF='dotnet ref/dmsh_xlate.dll' XLATE_NEW=aot/dmsh_xlate XLATE_REPORT=report.jsonl xlate_compare.py <jobs.json> <out dir>
"""
import filecmp, json, os, shlex, shutil, subprocess, sys, tempfile
from pathlib import Path


def run(cmd, jobs, out):
    r = subprocess.run(shlex.split(cmd) + [jobs, str(out)], capture_output=True, text=True, errors='replace')
    return r.returncode, r.stdout, r.stderr


def files(d):
    return sorted(str(p.relative_to(d)) for p in Path(d).rglob('*') if p.is_file())


def main():
    jobs, out = sys.argv[1], Path(sys.argv[2])
    with tempfile.TemporaryDirectory(prefix='xlate_cmp_') as t:
        ref, new = Path(t) / 'ref', Path(t) / 'new'
        ref.mkdir(); new.mkdir()
        rc_ref, so_ref, se_ref = run(os.environ['XLATE_REF'], jobs, ref)
        rc_new, so_new, se_new = run(os.environ['XLATE_NEW'], jobs, new)
        diffs = []
        if rc_ref != rc_new:
            diffs.append(f'exit code {rc_ref} (reference) vs {rc_new}')
        if so_ref != so_new:
            diffs.append('standard output differs')
        fr, fn = files(ref), files(new)
        if fr != fn:
            diffs.append(f'files: only reference {sorted(set(fr) - set(fn))}, only candidate {sorted(set(fn) - set(fr))}')
        same = [f for f in fr if f in fn and filecmp.cmp(ref / f, new / f, shallow=False)]
        for f in fr:
            if f in fn and f not in same:
                diffs.append(f'{f} differs')
        rep = os.environ.get('XLATE_REPORT')
        if rep:
            with open(rep, 'a') as fh:
                fh.write(json.dumps({'jobs': len(json.loads(Path(jobs).read_text())), 'files': len(fr), 'identical': len(same),
                                     'diffs': diffs, 'stdout_ref': so_ref[-2000:] if diffs else '', 'stdout_new': so_new[-2000:] if diffs else ''}) + '\n')
        out.mkdir(parents=True, exist_ok=True)
        for f in fn:
            dst = out / f
            dst.parent.mkdir(parents=True, exist_ok=True)
            shutil.copy2(new / f, dst)
        sys.stdout.write(so_new)
        sys.stderr.write(se_new)
        if diffs:
            sys.stderr.write('[xlate_compare] the native translator differs from the reference: ' + '; '.join(diffs) + '\n')
            return 1
        return rc_new


if __name__ == '__main__':
    sys.exit(main())
