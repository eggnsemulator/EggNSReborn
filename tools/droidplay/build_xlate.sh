#!/usr/bin/env bash
# SPDX-FileCopyrightText: Copyright 2026 Egg NS Reborn contributors
# SPDX-License-Identifier: GPL-3.0-or-later
# Builds DroidPlay's shader translator (dm/gfx/tools/dmsh_xlate) ahead of time (NativeAOT) for a runtime ID:
#
#   build_xlate.sh <droidplay-core checkout> <rid: linux-arm64 | linux-bionic-arm64 | ...> <out dir>
#
# It compiles a patched copy of Program.cs, so the translator runs without reflection-based JSON (JsonArray.Add<T> of an int
# needs code generated at run time, which a native build has not: the res.json of a shader with 1D texel fetches failed) and
# without .NET's crypto (OpenSSL, which Android lacks: xlate/ManagedSha256.cs instead). The copy writes the same bytes. The original Program.cs and csproj stay the embedded sources, so --source-sha, by which DroidPlay
# checks its translator (dmsh_chain.py), is the same as the reference translator's. linux-bionic-* needs the Android NDK's
# clang first in PATH (toolchains/llvm/prebuilt/<host>/bin).
set -euo pipefail
[ $# -eq 3 ] || { echo "usage: $0 <droidplay-core checkout> <rid> <out dir>" >&2; exit 1; }
src=$(cd "$1" && pwd); rid=$2; out=$3
here=$(cd "$(dirname "$0")" && pwd)
tool=$src/dm/gfx/tools/dmsh_xlate
work=$(mktemp -d); trap 'rm -rf "$work"' EXIT
proj=$work/dmsh_xlate
mkdir -p "$proj"

python3 - "$tool/Program.cs" "$proj/Program.cs" <<'EOF'
import sys
s = open(sys.argv[1], encoding='utf-8').read()
fixes = [
    ('foreach (int h in acc.Fetch1D) f1.Add(h);', 'foreach (int h in acc.Fetch1D) f1.Add(JsonValue.Create(h));', 1),
    # .NET's SHA-256 needs OpenSSL, which Android lacks: the source-sha and the vertex shaders' instance check (ManagedSha256.cs)
    ('System.Security.Cryptography.SHA256.HashData(', 'ManagedSha256.HashData(', 2),
]
for old, new, want in fixes:
    n = s.count(old)
    if n != want:
        sys.exit(f'build_xlate.sh: expected {want} of "{old}" in Program.cs, found {n}: check the patch against this DroidPlay version')
    s = s.replace(old, new)
open(sys.argv[2], 'w', encoding='utf-8', newline='').write(s)
EOF

cat > "$proj/dmsh_xlate.csproj" <<EOF
<Project Sdk="Microsoft.NET.Sdk">
  <PropertyGroup>
    <OutputType>Exe</OutputType>
    <TargetFramework>net10.0</TargetFramework>
    <Nullable>disable</Nullable>
    <AllowUnsafeBlocks>true</AllowUnsafeBlocks>
    <AssemblyName>dmsh_xlate</AssemblyName>
    <RootNamespace>dmsh_xlate</RootNamespace>
    <PublishAot>true</PublishAot>
    <InvariantGlobalization>true</InvariantGlobalization>
    <StripSymbols>true</StripSymbols>
    <EnableDefaultCompileItems>false</EnableDefaultCompileItems>
  </PropertyGroup>
  <ItemGroup>
    <Compile Include="Program.cs" />
    <Compile Include="$here/xlate/ManagedSha256.cs" />
    <ProjectReference Include="$src/dm/third_party/ryujinx/src/Ryujinx.Graphics.Shader/Ryujinx.Graphics.Shader.csproj" />
    <ProjectReference Include="$src/dm/third_party/ryujinx/src/Ryujinx.Common/Ryujinx.Common.csproj" />
    <EmbeddedResource Include="$tool/Program.cs" LogicalName="src0" />
    <EmbeddedResource Include="$tool/dmsh_xlate.csproj" LogicalName="src1" />
  </ItemGroup>
  <ItemGroup Condition="\$(RuntimeIdentifier.StartsWith('linux-bionic'))">
    <LinkerArg Include="-Wl,--undefined-version" />
    <LinkerArg Include="-Wl,-z,max-page-size=16384" />
  </ItemGroup>
</Project>
EOF

extra=()
case "$rid" in linux-bionic-*) extra=(-p:DisableUnsupportedError=true -p:PublishAotUsingRuntimePack=true) ;; esac
mkdir -p "$out"
dotnet publish "$proj/dmsh_xlate.csproj" -c Release -r "$rid" -o "$out" "${extra[@]}" -nologo > "$out/build.log" 2>&1 \
    || { tail -60 "$out/build.log"; exit 1; }
echo "AOT and trim warnings:"
grep -oE "warning IL[0-9]+[^[]*" "$out/build.log" | sort | uniq -c | sort -rn | head -40 || true
rm -f "$out"/*.dbg "$out"/*.pdb
ls -la "$out"
