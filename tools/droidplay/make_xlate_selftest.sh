#!/usr/bin/env bash
# SPDX-FileCopyrightText: Copyright 2026 Egg NS Reborn contributors
# SPDX-License-Identifier: GPL-3.0-or-later
# The shader translator's self-test (src/android/droidplay/src/main/assets/droidplay/xlate_selftest.json): DroidPlay's translator
# tests run with its prebuilt reference translator (under dotnet), every call recorded by xlate_capture.py: the jobs, their input
# files and SHA-256 of what the reference wrote. The phone runs the same jobs with the native translator and compares
# (DroidPlayXlate.kt). Run again after a DroidPlay update (tools/android/sync_droidplay.sh).
#   make_xlate_selftest.sh <droidplay-core checkout at UPSTREAM.txt's commit>
set -euo pipefail
here=$(cd "$(dirname "$0")" && pwd); root=$(cd "$here/../.." && pwd)
src=$(cd "$1" && pwd)
cap=$(mktemp); trap 'rm -f "$cap"' EXIT
export REF=$src/dm/gfx/tools/dmsh_xlate_bin/dmsh_xlate.dll CAP=$cap DMSH_TEST_XLATE=$here/xlate_capture.py
cd "$src"
for f in $(grep -l DMSH_TEST_XLATE dm/gfx/tests/test_*.py dm/tools/tests/test_*.py); do
    timeout 300 python3 -m unittest "$f" > /dev/null 2>&1 || true
done
python3 - "$cap" "$root/src/android/droidplay/src/main/assets/droidplay/xlate_selftest.json" "$(dotnet "$REF" --source-sha)" <<'PY'
import json, sys
rows = [json.loads(l) for l in open(sys.argv[1])]
inputs = {}
for r in rows: inputs.update(r.pop('inputs'))
out = {'source_sha': sys.argv[3], 'inputs': inputs, 'calls': rows}
import os; os.makedirs(os.path.dirname(sys.argv[2]), exist_ok=True)
json.dump(out, open(sys.argv[2], 'w'), separators=(',', ':'))
print(f"{len(rows)} calls, {sum(len(r['jobs']) for r in rows)} jobs, {len(inputs)} input files -> {sys.argv[2]} ({os.path.getsize(sys.argv[2])} bytes)")
PY
python3 "$here/xlate_selftest_vs.py" "$root/src/android/droidplay/src/main/assets/droidplay/xlate_selftest.json"
