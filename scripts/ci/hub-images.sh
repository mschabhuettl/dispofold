#!/usr/bin/env bash
# The images from Docker Hub that the job compose of ci.yml needs (scripts/ci/pull-image.sh pulls them before the
# build): the database of docker-compose.yml and the FROM lines of the two Dockerfiles, one per line; scratch, earlier
# stages of the same file and references with a variable left out.
# Usage: scripts/ci/hub-images.sh
set -euo pipefail
ROOT=$(cd "$(dirname "$0")/../.." && pwd)
# shellcheck disable=SC2016 # a literal ${ of the compose file
sed -n 's/.*image: \${POSTGRES_IMAGE:-\([^}]*\)}.*/\1/p' "$ROOT/docker-compose.yml"
awk 'FNR == 1 { split("", stage) }
  toupper($1) == "FROM" {
    for (i = 2; i <= NF; i++) if ($i !~ /^--/) break
    if ($i != "scratch" && !($i in stage) && $i !~ /\$/) print $i
    if (toupper($(i + 1)) == "AS") stage[$(i + 2)] = 1
  }' \
  "$ROOT/backend/Dockerfile" "$ROOT/frontend/Dockerfile"
