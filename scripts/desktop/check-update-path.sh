#!/usr/bin/env bash
# The update path of the Linux desktop program on real data (docs/betrieb.md, "Update"): a data folder made by an
# older version is opened by a newer one, worked in, backed up and restored. Two phases in one data folder, each a
# start of the program in browser mode driven through Playwright (as check-browser-mode.sh):
#   create <root> <data> <state.json>   with the OLD version: unlock (first start), demo data, plan 2027-01, state saved
#   reopen <root> <data> <state.json>   with the NEW version: unlock with the same password, the plan and the master
#                                       data are as the old version left them, planning again works, a full backup,
#                                       a change, the restore: the saved state is back
# <root> is the extracted package (<root>/usr/bin/dispofold, dpkg-deb -x). The folders are kept (not removed).
# Needs: xvfb-run (when no display is set), dbus-run-session, Node.js 22, frontend/node_modules with Playwright and Chromium.
set -euo pipefail
if [ -z "${DISPLAY:-}" ]; then exec xvfb-run -a "$0" "$@"; fi
ROOT=$(cd "$(dirname "$0")/../.." && pwd)
PHASE=${1:?create or reopen}
APP=$(cd "${2:?root of the extracted package}" && pwd)/usr/bin/dispofold
DATA=${3:?data folder}
STATE=${4:?state file}
[ -x "$APP" ] || { echo "check-update-path: FAILED, $APP missing"; exit 1; }
WORK=$(mktemp -d)
SHELL_PID=
cleanup() {
  if [ -n "$SHELL_PID" ] && kill -0 "$SHELL_PID" 2>/dev/null; then kill -- "-$SHELL_PID" 2>/dev/null || true; sleep 2; fi
  rm -rf "${WORK:?}"
}
trap cleanup EXIT
mkdir -p "$WORK/state" "$WORK/run"
chmod 700 "$WORK/run"
export XDG_STATE_HOME=$WORK/state XDG_RUNTIME_DIR=$WORK/run
printf '#!/bin/sh\nprintf "%%s" "$1" > "%s/launch-path.tmp" && mv "%s/launch-path.tmp" "%s/launch-path"\n' \
  "$WORK" "$WORK" "$WORK" > "$WORK/browser.sh"
chmod +x "$WORK/browser.sh"
export BROWSER=$WORK/browser.sh
setsid dbus-run-session -- "$APP" --browser --data "$DATA" > "$WORK/shell.log" 2>&1 &
SHELL_PID=$!
status=0
node "$ROOT/scripts/desktop/check-update-path.mjs" "$WORK" "$PHASE" "$STATE" || status=$?
for _ in $(seq 1 90); do kill -0 "$SHELL_PID" 2>/dev/null || break; sleep 1; done
if kill -0 "$SHELL_PID" 2>/dev/null; then
  echo "FAIL  program still running after quit"; status=1
else
  wait "$SHELL_PID" && code=0 || code=$?
  if [ "$code" = 0 ]; then echo "PASS  program ended with 0"; else echo "FAIL  program ended with $code"; status=1; fi
fi
if [ "$PHASE" = reopen ] && ! compgen -G "$DATA/daten/sicherungen/vor-*" >/dev/null; then
  echo "FAIL  no automatic copy of the data before the first start of this version (daten/sicherungen/vor-*)"; status=1
fi
if [ "$status" != 0 ]; then
  echo "--- program log"; grep -v -E 'dbus|portal|libEGL|^\s*$' "$WORK/shell.log" | tail -40
  echo "check-update-path $PHASE: FAILED"; exit 1
fi
echo "check-update-path $PHASE: OK"
