#!/bin/bash
# Redraws nzbcast.ico from nzbcast.svg, using macOS sips and python3 (from Xcode Command Line Tools).
# Run it after changing the drawing.
set -euo pipefail
cd "$(dirname "$0")"

sizes=(16 24 32 48 64 128 256)
work_folder=$(mktemp -d)
trap 'rm -rf "$work_folder"' EXIT

for size in "${sizes[@]}"; do
    sips -s format png -z "$size" "$size" nzbcast.svg --out "$work_folder/$size.png" >/dev/null
done

python3 - "$work_folder" nzbcast.ico "${sizes[@]}" <<'EOF'
import pathlib, struct, sys

ICO_HEADER_SIZE = 6
ICO_ENTRY_SIZE = 16

folder = pathlib.Path(sys.argv[1])
sizes = [int(value) for value in sys.argv[3:]]
images = [(size, (folder / f"{size}.png").read_bytes()) for size in sizes]

offset = ICO_HEADER_SIZE + ICO_ENTRY_SIZE * len(images)
entries = []
for size, data in images:
    dimension = 0 if size == 256 else size
    entries.append(struct.pack("<BBBBHHII", dimension, dimension, 0, 0, 1, 32, len(data), offset))
    offset += len(data)

with open(sys.argv[2], "wb") as out:
    out.write(struct.pack("<HHH", 0, 1, len(images)))
    for entry in entries:
        out.write(entry)
    for _, data in images:
        out.write(data)
EOF
