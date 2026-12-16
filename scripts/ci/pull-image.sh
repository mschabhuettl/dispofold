#!/usr/bin/env bash
# Pulls images from Docker Hub for a test on a CI runner (compose in ci.yml, flatpak/remote-test-container.sh), with
# up to three tries, each from another way in. The runner image brings a Docker Hub login of its own
# (~/.docker/config.json); on 16 December 2026 Docker Hub refused it ("unauthorized: incorrect username or
# password") and then locked it ("toomanyrequests: too many failed login attempts"), and every docker pull, run and
# compose failed. Try 1 pulls with that login (the higher limit), try 2 right away without it (an empty
# DOCKER_CONFIG, anonymous, so that no further refused login prolongs the lock), try 3 anonymously over mirror.gcr.io
# as registry mirror of dockerd (set here, dockerd restarted; images pulled before stay). Once a way failed, the
# further images start at the next one. Only an error of Docker Hub's registry or login counts (unauthorized,
# authentication required, toomanyrequests, failed to fetch the oauth token, 5xx, timeouts, refused connections); any
# other error (manifest unknown, ...) fails at once. One line of the log per image says the try and the way. If it
# ended past try 1, the later steps of the job (GITHUB_ENV) get the empty DOCKER_CONFIG too, so that a build's FROM
# lines do not send the refused login again.
# After the third failure:
# "Docker Hub refused the runner after 3 attempts; external, re-run later".
# An image with a digest is the same over every way (docker checks the digest); a tag without one (ubuntu:24.04, ...)
# comes over the mirror as the mirror has it, which may lag a moved tag. Never for a job that publishes an image or
# pushes to Docker Hub: there Docker Hub with its own login stays the only source.
# Usage: scripts/ci/pull-image.sh <image>...
# Environment (for scripts/ci/test-retry.sh): DOCKER_DAEMON_JSON (default /etc/docker/daemon.json)
set -euo pipefail
daemon=${DOCKER_DAEMON_JSON:-/etc/docker/daemon.json}
sudo=
[ "$(id -u)" = 0 ] || sudo=sudo
anon=${RUNNER_TEMP:-/tmp}/docker-anonymous
mkdir -p "$anon"
external='unauthorized|authentication required|incorrect username or password|toomanyrequests|failed to fetch oauth token|failed to authorize|HTTP status: 5[0-9][0-9]|HTTP 5[0-9][0-9]|status code 5[0-9][0-9]|Internal Server Error|Service Unavailable|Bad Gateway|Gateway Time-?out|timeout|timed out|context deadline exceeded|connection reset|connection refused|no such host|unexpected EOF'
ways=("" "via the runner's login" "anonymously" "anonymously over the mirror mirror.gcr.io")
mirror() {
  base='{}'
  [ ! -s "$daemon" ] || base=$($sudo cat "$daemon")
  new=$(jq '."registry-mirrors" = ((."registry-mirrors" // []) + ["https://mirror.gcr.io"] | unique)' <<<"$base") \
    || { echo "pull-image: $daemon is no JSON, no mirror"; exit 1; }
  printf '%s\n' "$new" | $sudo tee "$daemon" > /dev/null
  $sudo systemctl restart docker || { echo "pull-image: dockerd not restarted, no mirror"; exit 1; }
  for _ in $(seq 30); do docker info > /dev/null 2>&1 && return 0; sleep 1; done
  echo "pull-image: dockerd did not come back after the restart"
  exit 1
}
try=1
for image in "$@"; do
  while :; do
    code=0
    if [ "$try" = 1 ]; then
      out=$(docker pull -q "$image" 2>&1) || code=$?
    else
      out=$(DOCKER_CONFIG=$anon docker pull -q "$image" 2>&1) || code=$?
    fi
    if [ "$code" = 0 ]; then
      echo "pull-image: $image at try $try of 3, ${ways[try]}"
      break
    fi
    printf '%s\n' "$out"
    grep -q -i -E "$external" <<<"$out" || exit "$code"
    if [ "$try" = 3 ]; then
      echo "::error::Docker Hub refused the runner after 3 attempts; external, re-run later"
      exit 1
    fi
    try=$((try + 1))
    [ "$try" != 3 ] || mirror
  done
done
if [ "$try" != 1 ] && [ -n "${GITHUB_ENV:-}" ]; then
  echo "DOCKER_CONFIG=$anon" >> "$GITHUB_ENV"
  echo "pull-image: the later steps of this job use Docker anonymously too"
fi
