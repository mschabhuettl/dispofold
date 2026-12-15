#!/usr/bin/env bash
# Checks the live package sources after a release, as the documentation tells a user (docs/betrieb.md): in a
# container of a distribution, the key and packaging/repo/dispofold.sources or dispofold.repo as they are, then
# installs dispofold and expects <version>.
# Usage: scripts/release/check-package-source.sh <image> <version>
set -euo pipefail
IMAGE=${1:?image}
VERSION=${2:?version}
ROOT=$(cd "$(dirname "$0")/../.." && pwd)
NAME="dispofold-source-check-$$"
trap 'docker rm -f "$NAME" > /dev/null 2>&1 || true' EXIT
docker run -d --name "$NAME" "$IMAGE" sleep infinity > /dev/null
run() { docker exec "$NAME" sh -c "$1"; }
case "$IMAGE" in
  *debian* | *ubuntu*)
    # the source is https: certificates first
    run 'apt-get update -q && apt-get install -y -q ca-certificates > /dev/null && mkdir -p /etc/apt/keyrings'
    docker cp "$ROOT/packaging/repo/dispofold-packages.asc" "$NAME:/etc/apt/keyrings/dispofold.asc"
    docker cp "$ROOT/packaging/repo/dispofold.sources" "$NAME:/etc/apt/sources.list.d/dispofold.sources"
    run 'apt-get update -q'
    run 'DEBIAN_FRONTEND=noninteractive apt-get install -y -q dispofold > /dev/null'
    got=$(run "dpkg-query -W -f '\${Version}' dispofold")
    ;;
  *fedora*)
    docker cp "$ROOT/packaging/repo/dispofold.repo" "$NAME:/etc/yum.repos.d/dispofold.repo"
    run 'dnf -y -q install dispofold'
    got=$(run "rpm -q --qf '%{VERSION}' dispofold")
    ;;
  *opensuse*)
    docker cp "$ROOT/packaging/repo/dispofold.repo" "$NAME:/etc/zypp/repos.d/dispofold.repo"
    run 'zypper -n --gpg-auto-import-keys install dispofold > /dev/null'
    got=$(run "rpm -q --qf '%{VERSION}' dispofold")
    ;;
  *) echo "unknown distribution: $IMAGE" >&2; exit 1 ;;
esac
[ "${got%%-*}" = "$VERSION" ] || { echo "installed $got from the source, expected $VERSION" >&2; exit 1; }
echo "package source on $IMAGE: dispofold $VERSION installed"
