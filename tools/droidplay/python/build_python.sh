#!/usr/bin/env bash
# SPDX-FileCopyrightText: Copyright 2026 Egg NS Reborn contributors
# SPDX-License-Identifier: GPL-3.0-or-later
# Python for DroidPlay's tools on the phone (preparing games without a computer), built for the app:
#
#   build_python.sh <droidplay-core checkout> <out dir>        (the Android NDK in ANDROID_NDK_LATEST_HOME or ANDROID_NDK_HOME)
#
# <out>/jniLibs/arm64-v8a/   libpython3.14.so with the OpenSSL and SQLite its modules load (python.org's Android embeddable package),
#                            libdpython.so (launcher.c: the interpreter as a program, so the app runs it in processes of its own)
#                            and libcapstone.so (Capstone 5, the disassembler of DroidPlay's code rewriter, built here)
# <out>/assets/droidplay/    python.zip: the standard library (lib/python3.14, tests and GUI modules left out) and site-packages
#                            (Capstone's binding, lz4 with its C modules built here, fontTools);
#                            core.zip: DroidPlay's tools (ship_tree.py's selection of the pinned checkout);
#                            python_selftest.txt: DroidPlay's test files the phone runs (selftest_tests.txt);
#                            python.stamp: what the app compares to unpack them again (DroidPlayPython.kt)
set -euo pipefail
[ $# -eq 2 ] || { echo "usage: $0 <droidplay-core checkout> <out dir>" >&2; exit 1; }
src=$(cd "$1" && pwd); mkdir -p "$2"; out=$(cd "$2" && pwd)
here=$(cd "$(dirname "$0")" && pwd)
PY=3.14.8; PY_SHA256=11324313957da3736f44e90257304d288864321a4dd376ed0cc35a54eacf9a33; PYV=3.14; CAPSTONE=5.0.7; LZ4=4.4.5; FONTTOOLS=4.67.0; API=29
ndk="${ANDROID_NDK_LATEST_HOME:-${ANDROID_NDK_HOME:?the Android NDK}}"
tc=$ndk/toolchains/llvm/prebuilt/linux-x86_64
cc="$tc/bin/aarch64-linux-android$API-clang"
work=$(mktemp -d); trap 'rm -rf "$work"' EXIT
libs=$out/jniLibs/arm64-v8a; assets=$out/assets/droidplay
mkdir -p "$libs" "$assets"

echo "== Python $PY for Android"
curl -sSfL -o "$work/py.tgz" "https://www.python.org/ftp/python/$PY/python-$PY-aarch64-linux-android.tar.gz"
echo "$PY_SHA256  $work/py.tgz" | sha256sum -c --quiet || { echo "python-$PY-aarch64-linux-android.tar.gz is not the file pinned here" >&2; exit 1; }
mkdir "$work/py" && tar xzf "$work/py.tgz" -C "$work/py"
prefix=$work/py/prefix
cp "$prefix/lib/libpython$PYV.so" "$prefix/lib/libcrypto_python.so" "$prefix/lib/libssl_python.so" "$prefix/lib/libsqlite3_python.so" "$libs/"

echo "== launcher"
"$cc" -O2 -fPIE -pie -I"$prefix/include/python$PYV" "$here/launcher.c" -L"$prefix/lib" -lpython$PYV \
    -Wl,-rpath,'$ORIGIN' -Wl,-z,max-page-size=16384 -o "$libs/libdpython.so"

echo "== Capstone $CAPSTONE"
git clone -q --depth 1 --branch "$CAPSTONE" https://github.com/capstone-engine/capstone.git "$work/cs"
cmake -S "$work/cs" -B "$work/cs/build" -G Ninja -DCMAKE_BUILD_TYPE=Release -DCMAKE_TOOLCHAIN_FILE="$ndk/build/cmake/android.toolchain.cmake" \
    -DANDROID_ABI=arm64-v8a -DANDROID_PLATFORM=android-$API -DBUILD_SHARED_LIBS=ON -DCAPSTONE_BUILD_TESTS=OFF -DCAPSTONE_BUILD_CSTOOL=OFF \
    -DCAPSTONE_ARCHITECTURE_DEFAULT=OFF -DCAPSTONE_ARM64_SUPPORT=ON -DCAPSTONE_ARM_SUPPORT=ON \
    -DCMAKE_SHARED_LINKER_FLAGS="-Wl,-z,max-page-size=16384" > /dev/null
cmake --build "$work/cs/build" > /dev/null
cp "$work/cs/build/libcapstone.so" "$libs/"
"$tc/bin/llvm-strip" --strip-unneeded "$libs/libcapstone.so"

site=$work/site
mkdir -p "$site"
cp -r "$work/cs/bindings/python/capstone" "$site/capstone"
rm -rf "$site/capstone/lib" "$site/capstone/include"

echo "== lz4 $LZ4"
python3 -m pip download -q --no-binary :all: --no-deps -d "$work" "lz4==$LZ4"
tar xzf "$work/lz4-$LZ4.tar.gz" -C "$work"
l=$work/lz4-$LZ4
cp -r "$l/lz4" "$site/lz4"
find "$site/lz4" -name "*.c" -delete
printf '__version__ = version = "%s"\n' "$LZ4" > "$site/lz4/version.py"
ext=cpython-${PYV/./}-aarch64-linux-android.so
build_ext() {   # <module path under lz4/> <sources...>
    local mod=$1; shift
    "$cc" -O3 -fPIC -shared -DNDEBUG -I"$prefix/include/python$PYV" -I"$l/lz4libs" "$@" -L"$prefix/lib" -lpython$PYV \
        -Wl,-z,max-page-size=16384 -o "$site/lz4/$mod.$ext"
}
build_ext _version "$l/lz4/_version.c" "$l/lz4libs/lz4.c"
build_ext block/_block "$l/lz4/block/_block.c" "$l/lz4libs/lz4.c" "$l/lz4libs/lz4hc.c"
build_ext frame/_frame "$l/lz4/frame/_frame.c" "$l/lz4libs/lz4.c" "$l/lz4libs/lz4hc.c" "$l/lz4libs/lz4frame.c" "$l/lz4libs/xxhash.c"
build_ext stream/_stream "$l/lz4/stream/_stream.c" "$l/lz4libs/lz4.c" "$l/lz4libs/lz4hc.c"

echo "== fontTools $FONTTOOLS"
python3 -m pip download -q --no-deps --only-binary :all: --platform any --python-version "$PYV" --implementation py \
    -d "$work/ft" "fonttools==$FONTTOOLS"
python3 -m zipfile -e "$work"/ft/fonttools-*.whl "$work/ft/x"
cp -r "$work/ft/x/fontTools" "$site/fontTools"

echo "== python.zip"
std=$prefix/lib/python$PYV
python3 - "$std" "$site" "$assets/python.zip" <<'EOF'
import os, sys, zipfile
std, site, dst = sys.argv[1:]
skip_dirs = {'test', 'tests', 'idlelib', 'tkinter', 'turtledemo', 'ensurepip', 'lib2to3', '__pycache__', 'site-packages', 'venv', 'pydoc_data'}
skip_mods = ('_test', 'xxlimited', 'xxsubtype', '_xxtestfuzz', '_ctypes_test')
n = 0
with zipfile.ZipFile(dst, 'w', zipfile.ZIP_DEFLATED, compresslevel=9) as z:
    for base, arc in ((std, 'lib/python3.14'), (site, 'site-packages')):
        for root, dirs, files in os.walk(base):
            rel = os.path.relpath(root, base)
            dirs[:] = sorted(d for d in dirs if d not in skip_dirs and not (base == std and rel == '.' and d.startswith('config-')))
            for f in sorted(files):
                if f.endswith(('.pyc', '.a', '.exe')) or f.startswith(skip_mods) or f in ('turtle.py',):
                    continue
                z.write(os.path.join(root, f), os.path.normpath(os.path.join(arc, rel, f)))
                n += 1
print(f'python.zip: {n} files, {os.path.getsize(dst) >> 20} MiB')
EOF

echo "== core.zip"
python3 "$here/ship_tree.py" "$src" "$assets/core.zip"
( cd "$here" && zip -q -9 "$assets/core.zip" eggns_selftest.py )   # the self-test's runner, at the top of the tools

grep -v '^#' "$here/selftest_tests.txt" > "$assets/python_selftest.txt"
( cd "$assets" && sha256sum python.zip core.zip python_selftest.txt | sha256sum | cut -c1-16 ) > "$assets/python.stamp"
ls -la "$libs" "$assets"
