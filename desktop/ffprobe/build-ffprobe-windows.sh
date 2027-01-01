#!/bin/bash
# Builds ffprobe.exe for the Windows app from FFmpeg's source:
#   ./build-ffprobe-windows.sh <output folder>
# Needs MSYS2 with MinGW-w64 (gcc, zlib, make, curl, tar, xz, objdump). :desktop:buildFfprobe runs it.
set -euo pipefail

# To update, check the signature of the new archive as https://ffmpeg.org/download.html explains, then change both.
VERSION=9.1
SHA256=1a4d394ae63d190a526cd052eb4415c156b5c5e2df37efab41a7de0b8fde2433
SOURCE_URL=https://ffmpeg.org/releases/ffmpeg-$VERSION.tar.xz

[ $# -eq 1 ] || { echo "Usage: $0 <output folder>" >&2; exit 2; }

for tool in gcc make objdump curl tar xz sha256sum nproc; do
    if ! command -v "$tool" >/dev/null 2>&1; then
        echo "Missing required tool: $tool (run from an MSYS2 MinGW-w64 environment)" >&2
        exit 1
    fi
done

target=$(gcc -dumpmachine)
case "$target" in
    *mingw*) ;;
    *)
        echo "Expected a MinGW-w64 gcc, got: $target" >&2
        exit 1
        ;;
esac

mkdir -p "$1"
output_folder=$(cd "$1" && pwd)

work_folder=$(mktemp -d)
trap 'cd / && rm -rf "$work_folder"' EXIT
cd "$work_folder"

# Gives up on a download that stalls for a minute, then tries again.
curl --fail --silent --show-error --location \
    --connect-timeout 30 --speed-limit 1000 --speed-time 60 \
    --retry 3 --retry-all-errors \
    --output ffmpeg.tar.xz "$SOURCE_URL"
echo "$SHA256  ffmpeg.tar.xz" | sha256sum --check
tar -xf ffmpeg.tar.xz
cd "ffmpeg-$VERSION"

# Without --disable-autodetect, libraries installed in MSYS2 could be linked in and missing on other Windows machines.
# ffprobe only reads, so what writes, filters or records is left out. No GPL parts, so the LGPL applies.
# Static linking folds MinGW's runtime and zlib into ffprobe.exe so it needs only Windows system DLLs.
options=(
    --disable-autodetect
    --enable-zlib
    --disable-programs
    --enable-ffprobe
    --disable-doc
    --disable-encoders
    --disable-muxers
    --disable-filters
    --disable-devices
    --disable-debug
    --disable-x86asm
    --extra-ldflags=-static
)
./configure "${options[@]}"
make -j"$(nproc)" ffprobe.exe

# Every imported DLL must be a standard Windows system DLL; any MinGW or MSYS2 DLL fails the build.
system_dll_patterns=(
    advapi32
    'api-ms-win-crt-[a-z0-9-]+'
    bcrypt
    crypt32
    gdi32
    kernel32
    msvcrt
    ntdll
    ole32
    secur32
    shell32
    ucrtbase
    user32
    ws2_32
)
system_dlls="^($(IFS='|'; echo "${system_dll_patterns[*]}"))\.dll$"
dlls=$(objdump -p ffprobe.exe | awk '/^[[:space:]]*DLL Name:/ { sub(/\r$/, "", $3); print $3 }')
if [ -z "$dlls" ]; then
    echo "objdump reported no DLL imports for ffprobe.exe" >&2
    exit 1
fi
foreign_dlls=$(grep -viE "$system_dlls" <<< "$dlls" || true)
if [ -n "$foreign_dlls" ]; then
    printf 'ffprobe.exe needs DLLs that other Windows machines lack:\n%s\n' "$foreign_dlls" >&2
    exit 1
fi

cp ffprobe.exe LICENSE.md COPYING.LGPLv2.1 "$output_folder"
cat > "$output_folder/README.txt" <<EOF
ffprobe is part of FFmpeg $VERSION (https://ffmpeg.org), under the GNU Lesser General Public License version 2.1 or
later. See LICENSE.md and COPYING.LGPLv2.1.

It was built without changes from $SOURCE_URL
with desktop/ffprobe/build-ffprobe-windows.sh from NzbCast's source and these options:
${options[*]}

This software is based in part on the work of the Independent JPEG Group.
EOF
