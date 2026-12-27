#!/usr/bin/env bash
# SPDX-FileCopyrightText: Copyright 2026 Egg NS Reborn contributors
# SPDX-License-Identifier: GPL-3.0-or-later
# Moves the DroidPlay Core that Egg NS embeds (src/android/droidplay) to another release:
#
#   tools/android/sync_droidplay.sh <droidplay-core clone> <tag>
#
# Copies the tag's game-screen Java sources (dm/android/java/org/nxnative/android) into upstream/ and pins the tag in
# UPSTREAM.txt. Games must then be built with that same DroidPlay release: compare the tag's loader
# (dm/android/loader.c) and game activity in apk/AndroidManifest.xml with ours, then build.
set -euo pipefail

if [ $# -ne 2 ]; then
    echo "usage: $0 <droidplay-core clone> <tag>" >&2
    exit 1
fi
src=$1
tag=$2
root=$(cd "$(dirname "$0")/../.." && pwd)
module=$root/src/android/droidplay

git -C "$src" fetch --tags --quiet || true
commit=$(git -C "$src" rev-parse "$tag^{commit}")
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT
git -C "$src" archive "$commit" dm/android/java/org/nxnative/android LICENSE | tar -x -C "$work"

rm -rf "$module/upstream"
mkdir -p "$module/upstream/java/org/nxnative/android"
cp "$work"/dm/android/java/org/nxnative/android/*.java "$module/upstream/java/org/nxnative/android/"
cp "$work/LICENSE" "$module/upstream/LICENSE"

cat > "$module/UPSTREAM.txt" <<EOF
# The DroidPlay Core release this module embeds (tools/android/sync_droidplay.sh writes this file).
# Games imported into Egg NS must be built by this same DroidPlay version: its game app APK carries the game's
# host (libdmhost_<title ID>.so), which talks to these Java classes.
repo = https://github.com/enjoyerofslop/droidplay-core
tag = $tag
version = ${tag#v}
commit = $commit
EOF
echo "DroidPlay Core $tag synced ($commit); check loader.c and the manifest against the tag, then build."
