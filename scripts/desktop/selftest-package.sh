#!/usr/bin/env bash
# Runs the self-test of an installed Dispofold program (Linux or macOS): the real chain of window, launcher, bundled
# Java runtime and backend, driven through the page (open, demo data, plan, export, quit), and takes screenshots of
# the open window. Writes into <out-dir>: selftest.json (the program's result), selftest.log, window-*.png.
# Usage: scripts/desktop/selftest-package.sh <program binary> <out-dir>
#   Linux: /usr/bin/dispofold of the installed deb or rpm, run under Xvfb and a D-Bus session (xvfb-run,
#          dbus-run-session; screenshots with ImageMagick's import when it is there)
#   macOS: Dispofold.app/Contents/MacOS/dispofold (screenshots with screencapture)
#   Snap:  /snap/bin/dispofold of a snap installed with --dangerous; a strictly confined snap sees neither /tmp of
#          the machine nor hidden folders, so the work folder (TMPDIR, also of xvfb-run) is then $HOME/selftest-work
#          unless TMPDIR is set, and <out-dir> must be in $HOME; run it inside a user session (systemd --user and its
#          session bus, e.g. through systemd-run --user), as snapd tracks the program in a scope of the user's systemd
# EXPECT_EDITION: the edition the program must name (GET /api/desktop/info), when set.
# Needs: jq. Ends with 0 only when the program ends with 0 and its result is ok.
set -euo pipefail
case "${1:-}" in
  /snap/*)
    TMPDIR=${TMPDIR:-$HOME/selftest-work}
    mkdir -p "$TMPDIR"
    export TMPDIR
    case "$(realpath -m "${2:-.}")/" in "$HOME"/*) ;; *) echo "selftest: a snap writes only into $HOME, <out-dir> is outside"; exit 1 ;; esac
    ;;
esac
if [ "$(uname -s)" = Linux ] && [ -z "${DISPLAY:-}" ]; then
  # a snap keeps the user's session bus: snapd puts the program into a scope of the user's systemd through it
  case "${1:-}" in
    /snap/*) [ -n "${DBUS_SESSION_BUS_ADDRESS:-}" ] && exec xvfb-run -a -s "-screen 0 1440x900x24" "$0" "$@" ;;
  esac
  exec xvfb-run -a -s "-screen 0 1440x900x24" dbus-run-session -- "$0" "$@"
fi
APP=${1:?program binary}
OUT=${2:?output directory}
[ -x "$APP" ] || { echo "selftest: FAILED, $APP missing"; exit 1; }
mkdir -p "$OUT"
OUT=$(cd "$OUT" && pwd)
WORK=$(mktemp -d)
trap 'rm -rf "${WORK:?}"' EXIT
mkdir -p "$WORK/home" "$WORK/data"

shot() { # shot <name>
  case "$(uname -s)" in
    Darwin) screencapture -x "$OUT/window-$1.png" || true ;;
    *) if command -v import >/dev/null; then import -window root "$OUT/window-$1.png" || true; fi ;;
  esac
}

HOME="$WORK/home" "$APP" --selftest "$OUT/selftest.json" --data "$WORK/data" > "$OUT/selftest.log" 2>&1 &
PID=$!
# screenshots while the window is open (the whole run can take less than 15 s)
for at in $(seq 1 90); do
  kill -0 "$PID" 2>/dev/null || break
  case "$at" in 3|5|7|9|12|20|40|80) shot "$(printf '%02d' "$at")s" ;; esac
  sleep 1
done
code=0
wait "$PID" || code=$?
cat "$OUT/selftest.log"
echo "selftest: exit code $code"
jq -c '{ok, steps: [.steps[] | {name, ms, ok}]}' "$OUT/selftest.json" 2>/dev/null || echo "selftest: no result file"
if [ -n "${EXPECT_EDITION:-}" ]; then
  edition=$(jq -r '.steps[] | select(.name == "edition") | .detail' "$OUT/selftest.json" 2>/dev/null | cut -d' ' -f1)
  echo "selftest: edition ${edition:-none}"
  [ "$edition" = "$EXPECT_EDITION" ] || { echo "selftest: FAILED, edition not $EXPECT_EDITION"; exit 1; }
fi
# the app writes its log itself (with a rotation, ProcessRunner.logProperties): the file must exist and hold lines
if [ "$code" = 0 ]; then
  log=$(find "$WORK/data/daten/logs" -name 'app-*.log' ! -name '*.stderr.log' -size +0 2>/dev/null | head -n 1 || true)
  [ -n "$log" ] || { echo "selftest: FAILED, no log of the app in $WORK/data/daten/logs"; exit 1; }
  echo "selftest: log $(basename "$log") $(wc -l < "$log") lines"
fi
[ "$code" = 0 ] && jq -e '.ok == true' "$OUT/selftest.json" >/dev/null && echo "selftest: OK" && exit 0
echo "selftest: FAILED"
# what the app logged (the folder is deleted at exit): the end of its log, to see the cause of a failed step
for f in "$WORK"/data/daten/logs/app-*.log; do
  [ -s "$f" ] && { echo "--- end of $(basename "$f")"; tail -n 60 "$f"; }
done
exit 1
