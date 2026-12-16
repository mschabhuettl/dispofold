#!/usr/bin/env bash
# Downloads the Maven of the wrapper (backend/mvnw) unless it is there already, with up to 5 attempts: the wrapper
# itself tries once, so a transient error of Maven Central would fail the job. Run before the first ./mvnw in CI
# (branch runs also cache ~/.m2/wrapper/dists; a release fetches it fresh). The waits grow to 120 s, 5 minutes in all,
# as scripts/desktop/package.sh. The wrapper downloads quietly, so a failed attempt asks the address once more for the
# answer's status (429: Maven Central limits the requests per address). A wrong address or checksum still fails,
# after the last attempt.
set -euo pipefail
cd "$(dirname "$0")/../backend"
url=$(sed -n 's/^distributionUrl=//p' .mvn/wrapper/maven-wrapper.properties)
for attempt in 1 2 3 4 5; do
  ./mvnw -B -q --version >/dev/null && exit 0
  if ! status=$(curl -sS -o /dev/null -I -w '%{http_code}' "$url" 2>&1); then status="no answer: $status"; fi
  echo "Maven download failed (attempt $attempt of 5; the address answers now: ${status//$'\n'/ })" >&2
  [ "$attempt" = 5 ] || sleep $((attempt * 30))
done
exit 1
