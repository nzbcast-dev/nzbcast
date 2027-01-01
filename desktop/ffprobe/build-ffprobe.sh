#!/bin/bash
# Builds ffprobe for the Mac app from FFmpeg's source:
#   ./build-ffprobe.sh <oldest macOS it must run on> <output folder>
# Needs Apple's Command Line Tools. :desktop:buildFfprobe runs it.
set -euo pipefail

# To update, check the signature of the new archive as https://ffmpeg.org/download.html explains, then change both.
VERSION=9.1
SHA256=1a4d394ae63d190a526cd052eb4415c156b5c5e2df37efab41a7de0b8fde2433
SOURCE_URL=https://ffmpeg.org/releases/ffmpeg-$VERSION.tar.xz

[ $# -eq 2 ] || { echo "Usage: $0 <oldest macOS> <output folder>" >&2; exit 2; }

oldest_macos=$1
mkdir -p "$2"
output_folder=$(cd "$2" && pwd)

# Runs a build step with only what macOS brings. Compiler flags or tools from Homebrew could otherwise link in a library
# that other Macs lack. Apple's compiler and linker read MACOSX_DEPLOYMENT_TARGET.
isolated() {
    env -i PATH=/usr/bin:/bin:/usr/sbin:/sbin MACOSX_DEPLOYMENT_TARGET="$oldest_macos" "$@"
}

work_folder=$(mktemp -d)
trap 'rm -rf "$work_folder"' EXIT
cd "$work_folder"

# Gives up on a download that stalls for a minute, then tries again.
curl --fail --silent --show-error --location \
    --connect-timeout 30 --speed-limit 1000 --speed-time 60 \
    --retry 3 --retry-all-errors \
    --output ffmpeg.tar.xz "$SOURCE_URL"
echo "$SHA256  ffmpeg.tar.xz" | shasum --algorithm 256 --check
tar -xf ffmpeg.tar.xz
cd "ffmpeg-$VERSION"

# Without --disable-autodetect, libraries that happen to be on this Mac would be linked in and missing on others.
# ffprobe only reads, so what writes, filters or records is left out. No GPL parts, so the LGPL applies.
# On an Intel Mac, FFmpeg's faster decoding needs nasm, which Apple's tools lack. ffprobe does not need the speed.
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
)
isolated ./configure "${options[@]}"
isolated make -j"$(sysctl -n hw.ncpu)" ffprobe

# The first line of otool's output names ffprobe itself.
libraries=$(isolated otool -L ffprobe)
foreign_libraries=$(tail -n +2 <<< "$libraries" | grep -vE '^[[:space:]]*(/usr/lib|/System/Library)/' || true)
if [ -n "$foreign_libraries" ]; then
    printf 'ffprobe needs libraries that other Macs lack:\n%s\n' "$foreign_libraries" >&2
    exit 1
fi

cp ffprobe LICENSE.md COPYING.LGPLv2.1 "$output_folder"
cat > "$output_folder/README.txt" <<EOF
ffprobe is part of FFmpeg $VERSION (https://ffmpeg.org), under the GNU Lesser General Public License version 2.1 or
later. See LICENSE.md and COPYING.LGPLv2.1.

It was built without changes from $SOURCE_URL
with desktop/ffprobe/build-ffprobe.sh from NzbCast's source and these options:
${options[*]}

This software is based in part on the work of the Independent JPEG Group.
EOF
