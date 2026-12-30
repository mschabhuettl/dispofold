#!/usr/bin/env bash
# Deletes the artefacts of a dry run of the release workflow (docs/release.md, "Probelauf"): its packages carry the
# real next version number but throwaway keys and must never be taken for real ones. Kept only the self-test
# diagnostics that hold nothing installable (KEEP: result, log and screenshots); then checks that nothing else is left.
# The list of the API can show a deleted artefact for some seconds after the delete: the check is repeated
# (TRIES times, WAIT seconds apart), and what is still listed at the last one is an error.
# Usage: RELEASE_TOKEN=... scripts/release/probe-artifacts.sh <api-url> <owner/repo> <run id>
set -euo pipefail
API=${1:?api url}
REPO=${2:?owner/repo}
RUN=${3:?run id}
KEEP='^(macos-selftest|linux-arm64(-rpm)?-selftest|flatpak-(x86_64|aarch64)-selftest|appimage-selftest-[0-9]+)$'
TRIES=${TRIES:-6}
WAIT=${WAIT:-5}
HDR=$(mktemp)
trap 'rm -f "${HDR:?}"' EXIT
(umask 077 && printf 'Authorization: token %s\n' "${RELEASE_TOKEN:?RELEASE_TOKEN missing}" > "$HDR")
# "<id> <name>" per artefact of the run; more than one page is refused rather than half done
list() { curl -fsS --retry 6 -H @"$HDR" "$API/repos/$REPO/actions/runs/$RUN/artifacts?per_page=100" | python3 -I -c '
import json, sys
data = json.load(sys.stdin)
if data["total_count"] > len(data["artifacts"]):
    sys.exit("more artefacts than one page")
for a in data["artifacts"]:
    print(a["id"], a["name"])
'; }
deleted=0
while read -r id name; do
  [ -n "$id" ] || continue
  if [[ "$name" =~ $KEEP ]]; then echo "kept (diagnostics): $name"; continue; fi
  curl -fsS --retry 6 -o /dev/null -H @"$HDR" -X DELETE "$API/repos/$REPO/actions/artifacts/$id"
  echo "deleted: $name"
  deleted=$((deleted + 1))
done <<<"$(list)"
for try in $(seq "$TRIES"); do
  left=$(list | awk -v keep="$KEEP" '{ name = $2 } name !~ keep { print name }')
  [ -n "$left" ] || break
  echo "dry run artefacts: still listed at check $try of $TRIES: $(paste -sd' ' <<<"$left")"
  [ "$try" = "$TRIES" ] || sleep "$WAIT"
done
[ -z "$left" ] || { echo "dry run artefacts: still there after $TRIES checks: $left" >&2; exit 1; }
echo "dry run artefacts: $deleted deleted, only the self-test diagnostics left"
