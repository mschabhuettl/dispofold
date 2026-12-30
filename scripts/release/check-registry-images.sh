#!/usr/bin/env bash
# Tests the images of a version as an operator gets them from a registry: pulls both without a login, checks that
# Docker took the ones of this machine's platform, starts the stack from docker-compose.yml with them (PostgreSQL
# from its default image) and runs the smoke test against it. With a second registry, also checks that both hold
# the very same images (same digests). With DIGEST_BACKEND and DIGEST_FRONTEND (sha256:...), <version> must be
# exactly these images (the ones the release pushed).
# Usage: scripts/release/check-registry-images.sh <version> <registry/namespace> [<second registry/namespace>]
set -euo pipefail
VERSION=${1:?version}
REG=${2:?registry}
SECOND=${3:-}
cd "$(git rev-parse --show-toplevel)"
case "$(uname -m)" in
  x86_64) arch=amd64 ;;
  aarch64) arch=arm64 ;;
  *) echo "unknown machine $(uname -m)" >&2; exit 1 ;;
esac
again() { scripts/ci/retry.sh "30 60 120" "$@"; }
digest() { again docker buildx imagetools inspect "$1" | awk '$1 == "Digest:" && !d { d = $2 } END { print d }'; }
for service in backend frontend; do
  digest_var="DIGEST_${service^^}"
  if [ -n "${!digest_var:-}" ]; then
    got=$(digest "$REG/dispofold-$service:$VERSION")
    [ "$got" = "${!digest_var}" ] || { echo "dispofold-$service:$VERSION is $got, not the pushed ${!digest_var}" >&2; exit 1; }
  fi
  if [ -n "$SECOND" ]; then
    a=$(digest "$REG/dispofold-$service:$VERSION")
    b=$(digest "$SECOND/dispofold-$service:$VERSION")
    echo "dispofold-$service:$VERSION $REG $a, $SECOND $b"
    [ -n "$a" ] && [ "$a" = "$b" ] || { echo "digests differ" >&2; exit 1; }
  fi
  again docker pull -q "$REG/dispofold-$service:$VERSION"
  got=$(docker image inspect -f '{{.Architecture}}' "$REG/dispofold-$service:$VERSION")
  [ "$got" = "$arch" ] || { echo "dispofold-$service: $got instead of $arch" >&2; exit 1; }
done
export COMPOSE_PROJECT_NAME="dispofold-check-$$" COMPOSE_FILE=docker-compose.yml HTTP_PORT=0 REGISTRY="$REG" TAG="$VERSION"
ENV_FILE=$(mktemp)
cleanup() {
  local rc=$?
  [ "$rc" = 0 ] || docker compose --env-file "$ENV_FILE" logs --no-color >&2 || true
  docker compose --env-file "$ENV_FILE" down -v
  rm -f "$ENV_FILE"
}
trap cleanup EXIT
read -r CI_USER CI_PASSWORD < <(scripts/make-env.sh "$VERSION" "$ENV_FILE")
[ -z "${GITHUB_ACTIONS:-}" ] || echo "::add-mask::$CI_PASSWORD"
export CI_USER CI_PASSWORD
# the stack takes the images of this registry, not same-named local ones
images=$(docker compose --env-file "$ENV_FILE" config --images)
for service in backend frontend; do
  grep -xF "$REG/dispofold-$service:$VERSION" <<<"$images" || { echo "compose takes: $images" >&2; exit 1; }
done
# the database and the image of the smoke test from Docker Hub
smoke=alpine:3.22@sha256:49340b346798875b5592e5d420241f2f9cfba5f47e62ebb1446a1b34734e898f
again docker compose --env-file "$ENV_FILE" pull -q
again docker pull -q "$smoke"
docker compose --env-file "$ENV_FILE" up -d --wait --wait-timeout 600
docker run --rm -i -e CI_USER -e CI_PASSWORD --network "${COMPOSE_PROJECT_NAME}_default" \
  "$smoke" \
  sh -c '{ apk add -q --no-cache bash curl || { sleep 60; apk add -q --no-cache bash curl; }; } && bash -s http://frontend:8080 "$CI_USER" "$CI_PASSWORD"' < scripts/smoke-test.sh
echo "dispofold $VERSION from $REG on $arch: started, smoke test passed"
