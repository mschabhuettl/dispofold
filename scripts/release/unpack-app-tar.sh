#!/usr/bin/env bash
# Unpacks the app archive of the update bundle into a new folder, but only if every member is a file or a folder of
# quarkus-app or the launcher jar itself (no absolute path, no "..", no link, no device, no other top-level name).
# Usage: scripts/release/unpack-app-tar.sh <app.tar> <new folder>   (the release's update-bundle job; test: test-unpack-and-copy.sh)
set -euo pipefail
tar_file=${1:?app.tar}
out=${2:?folder}
python3 -I -c 'import sys, tarfile
for m in tarfile.open(sys.argv[1]):
    parts = m.name.split("/")
    if not (m.isfile() or m.isdir()) or m.name.startswith("/") or ".." in parts \
            or parts[0] not in ("quarkus-app", "dispofold-launcher.jar") \
            or parts[0] == "dispofold-launcher.jar" and (len(parts) > 1 or not m.isfile()):
        sys.exit(f"not a file of the app: {m.name}")' "$tar_file"
mkdir "$out"
tar -C "$out" --no-same-owner -xf "$tar_file"
