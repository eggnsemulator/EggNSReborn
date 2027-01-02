# SPDX-FileCopyrightText: Copyright 2026 Egg NS Reborn contributors
# SPDX-License-Identifier: GPL-3.0-or-later
"""One of DroidPlay's test files on the phone, as `python -m unittest <file>` runs it, less the tests named after it
(those Android can't run: python_selftest.txt says why). Usage: eggns_selftest.py <dm/.../test_x.py> [test name ...]"""
import sys
import unittest

path, skip = sys.argv[1], set(sys.argv[2:])
suite = unittest.defaultTestLoader.loadTestsFromName(path[:-3].replace('/', '.'))
unknown = set(skip)


def keep(s):
    out = unittest.TestSuite()
    for t in s:
        if isinstance(t, unittest.TestSuite):
            out.addTest(keep(t))
        elif getattr(t, '_testMethodName', None) in skip:
            unknown.discard(t._testMethodName)
        else:
            out.addTest(t)
    return out


suite = keep(suite)
if unknown:   # a name that matched nothing: the list went stale with a new DroidPlay
    sys.exit(f'no such test in {path}: {", ".join(sorted(unknown))}')
r = unittest.TextTestRunner(verbosity=1).run(suite)
sys.exit(0 if r.wasSuccessful() else 1)
