#!/usr/bin/env bash
# flatpak/remote-test.sh in a clean container of a distribution (Fedora, Debian, Ubuntu): the distribution's own
# flatpak, ostree and gpg, the program's self-test included (SELFTEST=1). Privileged, as bubblewrap needs it there.
# A system bus as on any desktop: flatpak 1.14 (Ubuntu 24.04) does not start an app without one.
# Usage: flatpak/remote-test-container.sh <image> <release-dir>...   (image e.g. fedora:latest, debian:stable)
# Needs: docker.
set -euo pipefail
IMAGE=${1:?image}
shift
ROOT=$(cd "$(dirname "$0")/.." && pwd)
mounts=()
dirs=()
i=0
for d in "$@"; do
  mounts+=(-v "$(cd "$d" && pwd):/releases/$i:ro")
  dirs+=("/releases/$i")
  i=$((i + 1))
done
case "$IMAGE" in
  # packages with retries (a mirror of the archive not in sync: scripts/ci/container-packages.sh)
  fedora*) setup='scripts/ci/container-packages.sh flatpak ostree gnupg2 python3 curl xorg-x11-server-Xvfb xorg-x11-xauth dbus-daemon jq ImageMagick' ;;
  debian* | ubuntu*) setup='scripts/ci/container-packages.sh flatpak ostree gnupg python3 curl ca-certificates xvfb xauth dbus-x11 jq imagemagick && mkdir -p /run/dbus && dbus-daemon --system --fork' ;;
  *) echo "remote-test-container: no setup for $IMAGE"; exit 1 ;;
esac
# Ubuntu: the third try of the packages from the runner's own mirror of the archive, if it has one
mirrors=()
case "$IMAGE" in
  ubuntu*)
    mirrors=(-e PACKAGE_MIRRORS=/run/runner-apt-mirrors.txt)
    [ ! -s /etc/apt/apt-mirrors.txt ] || mirrors+=(-v /etc/apt/apt-mirrors.txt:/run/runner-apt-mirrors.txt:ro)
    ;;
esac
# On a CI runner the image with retries and other ways in (scripts/ci/pull-image.sh); elsewhere docker run pulls it
[ "${GITHUB_ACTIONS:-}" != true ] || "$ROOT/scripts/ci/pull-image.sh" "$IMAGE"
docker run --rm --privileged -e SELFTEST=1 -v "$ROOT:/src:ro" "${mounts[@]}" "${mirrors[@]}" -w /src "$IMAGE" \
  bash -c "$setup && . /etc/os-release && echo \"\$PRETTY_NAME, \$(flatpak --version), \$(ostree --version | sed -n 2p)\" && flatpak/remote-test.sh ${dirs[*]}"
