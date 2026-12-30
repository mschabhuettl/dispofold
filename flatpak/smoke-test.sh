#!/usr/bin/env bash
# Smoke test of the Flatpak bundle: installs it into a new, empty user installation (the runtime comes from Flathub)
# and runs the program's self-test inside the sandbox with the permissions of the manifest: program window,
# launcher, bundled Java runtime and backend, then open, demo data, plan, export, quit
# (scripts/desktop/selftest-package.sh). Only the folders of the test are added to the sandbox.
# Writes into <out-dir>: selftest.json, selftest.log, window-*.png.
# Usage: flatpak/smoke-test.sh <dispofold-x.y.z-arch.flatpak> <out-dir>
# Needs: flatpak, xvfb-run, dbus-run-session, jq (ImageMagick's import for the screenshots).
set -euo pipefail
BUNDLE=$(realpath "${1:?bundle}")
OUT=${2:?output directory}
ID=io.github.mschabhuettl.Dispofold
ROOT=$(cd "$(dirname "$0")/.." && pwd)
mkdir -p "$OUT"
OUT=$(cd "$OUT" && pwd)
WORK=$(mktemp -d)
trap 'rm -rf "${WORK:?}"' EXIT

export FLATPAK_USER_DIR=$WORK/flatpak
"$ROOT/scripts/ci/retry.sh" "30 60 120" flatpak --user remote-add --if-not-exists flathub https://dl.flathub.org/repo/flathub.flatpakrepo
"$ROOT/scripts/ci/retry.sh" "30 60 120" flatpak --user install -y --noninteractive "$BUNDLE"
flatpak --user info "$ID" | grep -E '^ *(Ref|Version|Runtime|Installed):'
flatpak --user info --show-permissions "$ID"

# the program as selftest-package.sh starts it: through flatpak run, with the test folders (below the temporary
# folder) and the output folder added to the sandbox
TMPDIR=$WORK/tmp
export TMPDIR
mkdir -p "$TMPDIR"
cat > "$WORK/dispofold" <<SH
#!/bin/sh
exec flatpak run --user --filesystem="$TMPDIR" --filesystem="$OUT" $ID "\$@"
SH
chmod +x "$WORK/dispofold"
EXPECT_EDITION=flatpak "$ROOT/scripts/desktop/selftest-package.sh" "$WORK/dispofold" "$OUT"
