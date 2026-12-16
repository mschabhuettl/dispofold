#!/usr/bin/env bash
# The built-in updater with an AppImage (docs/release.md, "AppImage"): the launcher and Java runtime from inside the
# AppImage take a signed update from a folder source into ~/.local/share/dispofold/versionen, and the next start,
# from another path (an AppImage is mounted at a new place each time), runs the newer version. The program folder is
# made read-only before the first start, as the mount of an AppImage is: the update must land in the user folder.
# The launcher is started directly, not through AppRun and the shell; the program window is played by
# backend/src/test/desktop/ShellDriver.java. The usual start over FUSE is tested by scripts/desktop/test-appimage.sh.
# Usage: scripts/desktop/test-appimage-update.sh <AppImage> <signing key> <quarkus-app of the newer version> <newer version>
#   The AppImage must be built with the public key of <signing key> (DISPOFOLD_UPDATE_PUBLIC_KEY of
#   scripts/desktop/package.sh); the release key is never used. Needs: java 21 (for ShellDriver), curl, jq.
set -euo pipefail
IMG=$(realpath "${1:?AppImage}")
KEY=$(realpath "${2:?signing key}")
NEW_APP=$(realpath "${3:?quarkus-app of the newer version}")
NEW=${4:?newer version}
ROOT=$(cd "$(dirname "$0")/../.." && pwd)
DRIVER=$ROOT/backend/src/test/desktop/ShellDriver.java
WORK=$(mktemp -d)
PID=
cleanup() {
  if [ -n "$PID" ] && kill -0 "$PID" 2>/dev/null; then kill "$PID"; wait "$PID" || true; fi
  chmod -R u+w "${WORK:?}"
  rm -rf "${WORK:?}"
}
trap cleanup EXIT
fail() { echo "appimage update: FAILED, $*"; [ -f "$WORK/launcher.log" ] && tail -n 40 "$WORK/launcher.log"; exit 1; }
(cd "$WORK" && "$IMG" --appimage-extract > /dev/null)
jar=$(find "$WORK/squashfs-root" -path '*/app/dispofold-launcher.jar' | head -n 1)
[ -n "$jar" ] || fail "no launcher in the AppImage"
rel=${jar#"$WORK/squashfs-root/"}
rel=${rel%/app/dispofold-launcher.jar}
OLD=$(jq -r .version "$WORK/squashfs-root/$rel/app/bundle.json")
echo "program folder in the AppImage: $rel, version $OLD"
"$WORK/squashfs-root/$rel/runtime/bin/java" -cp "$jar" app.dispofold.desktop.update.SignTool bundle "$KEY" "$NEW_APP" \
  "$NEW" "$WORK/quelle" > /dev/null

export HOME=$WORK/home
# Java takes user.home from the system's user list, not from HOME; the launcher follows XDG_DATA_HOME
export XDG_DATA_HOME=$HOME/.local/share
VERSIONS=$HOME/.local/share/dispofold/versionen
STATE=$WORK/shell.json
READY=0
start() { # start <program folder>
  rm -f "$STATE" "$STATE.quit"
  READY=0
  java "$DRIVER" "$STATE" "e2e-Passwort-123" "$1/runtime/bin/java" -jar "$1/app/dispofold-launcher.jar" --shell \
    --program-dir "$1" --ready-timeout 90 >> "$WORK/launcher.log" 2>&1 &
  PID=$!
}
shell() { jq -r "$1" "$STATE" 2>/dev/null; }
wait_ready() { # wait_ready <version>
  for _ in $(seq 240); do
    if [ -f "$STATE" ] && [ "$(shell .readyCount)" -gt "$READY" ] && [ "$(shell .version)" = "$1" ]; then
      READY=$(shell .readyCount); PORT=$(shell .port); SESSION=$(shell .session)
      return 0
    fi
    kill -0 "$PID" 2> /dev/null || return 1
    sleep 0.5
  done
  return 1
}
api() { # api <method> <path> [curl args...]: the body
  local m=$1 p=$2; shift 2
  curl -fsS -X "$m" -H "X-Dispofold-Session: $SESSION" -H "Origin: dispofold://localhost" "http://127.0.0.1:$PORT$p" "$@"
}
quit() { touch "$STATE.quit"; wait "$PID" || true; PID=; }

# read-only like a mount; a write into it would fail the test
chmod -R a-w "$WORK/squashfs-root"
start "$WORK/squashfs-root/$rel"
wait_ready "$OLD" || fail "first start of $OLD"
api PUT /api/desktop/update/settings -H 'Content-Type: application/json' \
  -d "{\"source\":\"$WORK/quelle\",\"checkOnStart\":true}" > /dev/null
found=$(api GET '/api/desktop/update?check=true' | jq -r .available.version)
[ "$found" = "$NEW" ] || fail "the check found '$found', not $NEW"
api POST /api/desktop/update/install > /dev/null
wait_ready "$NEW" || fail "no restart into $NEW"
[ "$(jq -r .current "$VERSIONS/state.json")" = "$NEW" ] || fail "versionen/state.json: $(cat "$VERSIONS/state.json")"
echo "ok: $NEW installed into $VERSIONS from inside the AppImage"
quit

# the next start from another path, as a new mount of the same AppImage
mv "$WORK/squashfs-root" "$WORK/second-mount"
start "$WORK/second-mount/$rel"
wait_ready "$NEW" || fail "the next start did not run $NEW"
echo "ok: the next start runs $NEW, the program folder read-only throughout (application renewed in the user folder)"
quit
