#!/usr/bin/env bash
# End-to-end check of a running stack with synthetic data:
# log in, load demo data, plan a month, check the result and the exports.
# Usage: scripts/smoke-test.sh [base-url] [user] [password] [month]
# WARNING: replaces the master data of the instance with synthetic demo data.
set -euo pipefail
BASE=${1:-http://localhost:8080}
USER_NAME=${2:-planer}
PASSWORD=${3:-bitte-aendern}
MONTH=${4:-2027-01}
LIMIT=${SMOKE_TIME_LIMIT:-60}
JAR=$(mktemp)
OUT=$(mktemp -d)
trap 'rm -f "$JAR" "$JAR.backend"; rm -rf "${OUT:?}"' EXIT

anonymous=$(curl -s -o /dev/null -w '%{http_code}' "$BASE/api/me")
echo "without login: $anonymous"
[ "$anonymous" = 401 ] || { echo "FAILED: the API answers without login"; exit 1; }
# A chunked upload of a full backup without login, 30 MB and then a body that does not end: the web server passes
# it on as it comes, so the backend's 401 arrives at once. A web server that buffers the body first (to its own disk
# or memory) waits for the end and answers nothing within the time.
# curl's own exit status is written out: a timeout (28) fails the check below, not the script.
upload=$( { head -c 30000000 /dev/zero; sleep 20; } | curl -s -o /dev/null -w '%{http_code} %{time_total}' -m 12 \
  -X POST -T - -H 'Content-Type: application/octet-stream' "$BASE/api/backup/check"; echo " curl=$?")
echo "chunked upload without login: $upload"
read -r code seconds _ <<< "$upload"
[ "$code" = 401 ] && [ "${seconds%%.*}" -lt 10 ] \
  || { echo "FAILED: the upload without login is not answered with 401 at once"; exit 1; }
location=$(curl -fsS -c "$JAR" -o /dev/null -w '%{redirect_url}' \
  -d "j_username=$USER_NAME&j_password=$PASSWORD" "$BASE/j_security_check")
echo "login redirects to: $location"
[ "$location" = "$BASE/" ] || { echo "FAILED: login redirect leaves $BASE"; exit 1; }
api() { curl -fsS -b "$JAR" -H 'Content-Type: application/json' "$@"; }

echo "me: $(api "$BASE/api/me")"
# the guide built into the image: its first page, not the program's index.html the web server falls back to
guide=$(curl -fsS -b "$JAR" "$BASE/anleitung/index.html")
if ! echo "$guide" | grep -q '<h1 id="anleitung-für-die-dienstplanung">' || echo "$guide" | grep -qi '<!doctype'; then
  echo "FAILED: the built-in guide is missing: $(echo "$guide" | head -c 200)"; exit 1
fi
echo "guide: built in"
# every shipped plugin (plugins/*/plugin.json without testOnly) is in the image and listed
extensions=$(api "$BASE/api/extensions")
for manifest in "$(dirname "$0")"/../plugins/*/plugin.json; do
  grep -q '"testOnly": *true' "$manifest" && continue
  id=$(basename "$(dirname "$manifest")")
  echo "$extensions" | grep -q "\"id\":\"$id\"" || { echo "shipped plugin $id missing: $extensions"; exit 1; }
done
echo "import: $(api -X POST "$BASE/api/import/demo" | head -c 300)"
# a full backup and its check: the backend writes it to its folder on disk (a volume in Compose) and reads it back
api -o "$OUT/sicherung.dfsicherung" -d '{"password":"ein Passwort des Rauchtests"}' "$BASE/api/backup"
checked=$(curl -fsS -b "$JAR" -H 'Content-Type: application/octet-stream' \
  -H "Dispofold-Password: $(printf '%s' 'ein Passwort des Rauchtests' | base64)" \
  --data-binary @"$OUT/sicherung.dfsicherung" "$BASE/api/backup/check")
echo "backup: $(wc -c < "$OUT/sicherung.dfsicherung") bytes, check: $(echo "$checked" | head -c 120)"
echo "$checked" | grep -q '"verified":true' || { echo "FAILED: the backup does not check"; exit 1; }
# the backend's download asks a proxy not to buffer it (the web server hides the header from the client, so this
# asks the backend itself, at SMOKE_BACKEND such as http://backend:8080 in the stack's network)
if [ -n "${SMOKE_BACKEND:-}" ]; then
  location=$(curl -fsS -c "$JAR.backend" -o /dev/null -w '%{redirect_url}' \
    -d "j_username=$USER_NAME&j_password=$PASSWORD" "$SMOKE_BACKEND/j_security_check")
  [ "$location" = "$SMOKE_BACKEND/" ] || { echo "FAILED: login at the backend redirects to $location"; exit 1; }
  headers=$(curl -fsS -b "$JAR.backend" -H 'Content-Type: application/json' -D - -o /dev/null \
    -d '{"password":"ein Passwort des Rauchtests"}' "$SMOKE_BACKEND/api/backup" | tr -d '\r')
  buffering=$(grep -i '^x-accel-buffering:' <<< "$headers" || true)
  echo "backup download from the backend: $buffering"
  [ "${buffering,,}" = "x-accel-buffering: no" ] || { echo "FAILED: the backup download may be buffered"; exit 1; }
else
  echo "backup download from the backend: not checked (SMOKE_BACKEND not set)"
fi
# a run starts on the plan as it is now (its version, none without a plan)
version=$(api "$BASE/api/plans/$MONTH" | python3 -c 'import json,sys; print((json.load(sys.stdin).get("plan") or {}).get("updated") or "none")')
api -X POST -H "If-Match: $version" -d "{\"seed\":1,\"timeLimitSeconds\":$LIMIT}" "$BASE/api/plans/$MONTH/solve" >/dev/null

for _ in $(seq 1 $((LIMIT + 120))); do
  state=$(api "$BASE/api/plans/$MONTH")
  if ! echo "$state" | grep -q '"solving":true'; then
    break
  fi
  sleep 1
done
echo "$state" | grep -o '"status":"[A-Z]*"' | head -1
echo "$state" | grep -o '"score":"[^"]*"' | head -1

analysis=$(api "$BASE/api/plans/$MONTH/analysis")
hard=$(echo "$analysis" | grep -o '"hardViolations":[0-9]*' | head -1 | cut -d: -f2)
echo "hard violations: $hard"
[ "$hard" = "0" ] || { echo "FAILED: hard violations"; exit 1; }

for format in xlsx csv json; do
  curl -fsS -b "$JAR" -o "$OUT/plan.$format" "$BASE/api/plans/$MONTH/export?format=$format"
  size=$(wc -c < "$OUT/plan.$format")
  echo "export $format: $size bytes"
  [ "$size" -gt 1000 ] || { echo "FAILED: export $format too small"; exit 1; }
done
echo "smoke test: OK"
