#!/bin/bash
# Redraws nzbcast.icns from nzbcast.svg, with tools that come with macOS. Run it after changing the drawing.
set -euo pipefail
cd "$(dirname "$0")"

work_folder=$(mktemp -d)
trap 'rm -rf "$work_folder"' EXIT
iconset=$work_folder/nzbcast.iconset
mkdir "$iconset"

# macOS wants each size twice: as it is, and at double resolution for a Retina screen.
for size in 16 32 128 256 512; do
    double=$((size * 2))
    sips -s format png -z "$size" "$size" nzbcast.svg --out "$iconset/icon_${size}x${size}.png" >/dev/null
    sips -s format png -z "$double" "$double" nzbcast.svg --out "$iconset/icon_${size}x${size}@2x.png" >/dev/null
done

iconutil --convert icns --output nzbcast.icns "$iconset"
