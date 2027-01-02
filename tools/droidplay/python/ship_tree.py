#!/usr/bin/env python3
# SPDX-FileCopyrightText: Copyright 2026 Egg NS Reborn contributors
# SPDX-License-Identifier: GPL-3.0-or-later
"""The part of DroidPlay Core the app carries for preparing games on the phone (core.zip): its tracked files but the per-game
profiles (dm/games/<title ID>/, 469 MB: a game's comes when it is prepared), the host's C sources, the third-party tree,
documentation, CI files and prebuilt binaries and images. dm/games' own modules and dm/ios stay: the tools import and read them.
The profiles the phone's self-test needs stay too (TEST_PROFILES).
Usage: ship_tree.py <droidplay-core checkout> <out.zip>"""
import os, re, subprocess, sys, zipfile

src, dst = sys.argv[1:]
files = subprocess.run(['git', '-C', src, 'ls-files', '-z'], capture_output=True, check=True).stdout.decode().split('\0')
drop_dir = re.compile(r'^(dm/third_party/|dm/host/|docs/|\.github/|dm/gfx/tools/(dmsh_xlate_bin|spirv_cross_bin)/)')
drop_ext = re.compile(r'\.(dll|exe|dylib|so|a|lib|pdb|png|jpg|jpeg|ttf|otf|icns|ico|zip|tar|gz|xz|bin|mp4|webp)$', re.I)
# test_nsp_nup.py packs games of these profiles (a registered version that is an update; a base game); the other tests that name a profile
# skip without it or make their own
TEST_PROFILES = ('040074A01BF12000', '010015100B514000')
keep = []
for f in files:
    if not f:
        continue
    if f.startswith('dm/games/'):
        if f.count('/') != 2 and f.split('/')[2] not in TEST_PROFILES:   # dm/games/<title ID>/...: a game's own profile
            continue
    elif drop_dir.match(f) or drop_ext.search(f):
        continue
    keep.append(f)
with zipfile.ZipFile(dst, 'w', zipfile.ZIP_DEFLATED, compresslevel=9) as z:
    for f in sorted(keep):
        p = os.path.join(src, f)
        if os.path.isfile(p):
            z.write(p, f)
print(f'core.zip: {len(keep)} files, {os.path.getsize(dst) >> 20} MiB')
