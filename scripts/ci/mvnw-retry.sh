#!/usr/bin/env bash
# Runs the Maven wrapper of the current folder (./mvnw) and runs it again after a pause when a download from Maven
# Central failed: 429 (Central limits the requests per address), 5xx, a timeout, a file not found. Any other failure
# ends it at once with Maven's exit code, and so does every failure after tests have started: a failed test never runs
# again. Maven keeps what it has downloaded, so a new try goes on from there.
# Up to five tries, the pauses growing to 8 minutes. On 30 December 2026 an address stayed refused for more than 24
# minutes: a refused try takes about 4 minutes by itself (backend/.mvn/maven.config), so five tries last about 35
# minutes, and a job needs that on top of its usual time in timeout-minutes. A longer refusal needs a new run, which
# gets another address.
# Runs on macOS too (bash 3.2) and in the image build (backend/Dockerfile, MVNW=mvn).
# Usage: scripts/ci/mvnw-retry.sh <argument of mvnw>...   (in the folder of mvnw)
# Environment: MVNW (default ./mvnw); for scripts/ci/test-retry.sh MVNW_PAUSES (default "60 120 240 480")
set -uo pipefail
read -r -a pauses <<<"${MVNW_PAUSES:-60 120 240 480}"
tries=$((${#pauses[@]} + 1))
refused='Could not transfer (artifact|metadata)|Could not find artifact|status code: (429|5[0-9][0-9])'
out=$(mktemp)
trap 'rm -f "${out:?}"' EXIT
for ((try = 1; ; try++)); do
  code=0
  "${MVNW:-./mvnw}" "$@" 2>&1 | tee "$out" || code=$?
  [ "$code" = 0 ] && exit 0
  if [ "$try" = "$tries" ] || grep -q 'Tests run:' "$out" || ! grep -qE "$refused" "$out"; then exit "$code"; fi
  echo "a download from Maven Central failed (try $try of $tries), again in ${pauses[try - 1]} s" >&2
  sleep "${pauses[try - 1]}"
done
