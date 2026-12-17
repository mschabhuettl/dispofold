#!/usr/bin/env bash
# Runs a command; after a failure it waits and runs it again, once per pause given: "60 180" means up to three
# tries, with 60 and then 180 seconds before the second and the third. The exit code of the last try counts. The
# command gets the number of its try in RETRY_TRY (1, 2, ...).
# Usage: scripts/ci/retry.sh "<seconds> ..." <command> [<argument>...]
set -uo pipefail
read -r -a pauses <<<"$1"
shift
tries=$((${#pauses[@]} + 1))
for ((try = 1; ; try++)); do
  code=0
  RETRY_TRY=$try "$@" || code=$?
  [ "$code" = 0 ] && exit 0
  [ "$try" -lt "$tries" ] || exit "$code"
  echo "failed with exit code $code (try $try of $tries), again in ${pauses[try - 1]} s" >&2
  sleep "${pauses[try - 1]}"
done
