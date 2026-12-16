#!/usr/bin/env bash
# The images from Docker Hub that the job compose of ci.yml needs (scripts/ci/pull-image.sh pulls them before the
# build): the database of docker-compose.yml and the FROM lines of the two Dockerfiles, one per line, scratch left out.
# Usage: scripts/ci/hub-images.sh
set -euo pipefail
ROOT=$(cd "$(dirname "$0")/../.." && pwd)
# shellcheck disable=SC2016 # a literal ${ of the compose file
sed -n 's/.*image: \${POSTGRES_IMAGE:-\([^}]*\)}.*/\1/p' "$ROOT/docker-compose.yml"
awk '$1 == "FROM" { for (i = 2; i <= NF; i++) if ($i !~ /^--/) { if ($i != "scratch") print $i; break } }' \
  "$ROOT/backend/Dockerfile" "$ROOT/frontend/Dockerfile"
