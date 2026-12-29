#!/usr/bin/env bash
# Self-test of the rpm in a clean Fedora container: installs it with dnf (with its dependencies from the distribution),
# runs scripts/desktop/selftest-package.sh on /usr/bin/dispofold as an unprivileged user (window under Xvfb, backend,
# demo data, plan, export, backup and restore, then the run into a fresh data folder), removes it again.
# Usage: scripts/desktop/test-rpm.sh <rpm> <out-dir> [<image>]   Needs: docker.
set -euo pipefail
if [ "${1:-}" != --inside ]; then
  RPM=$(realpath "${1:?rpm}")
  OUT=${2:?output directory}
  IMAGE=${3:-fedora:43@sha256:f01112b9a1f1d0504ad962d9adfa401425033f8ab067e0a821904ebdde5b8ca5}
  ROOT=$(cd "$(dirname "$0")/../.." && pwd)
  mkdir -p "$OUT"
  OUT=$(cd "$OUT" && pwd)
  # On a CI runner the image with retries and other ways in (scripts/ci/pull-image.sh); elsewhere docker run pulls it
  [ "${GITHUB_ACTIONS:-}" != true ] || "$ROOT/scripts/ci/pull-image.sh" "$IMAGE"
  docker run --rm -v "$ROOT:/repo:ro" -v "$RPM:/in/dispofold.rpm:ro" -v "$OUT:/out" "$IMAGE" \
    bash /repo/scripts/desktop/test-rpm.sh --inside
  exit $?
fi
/repo/scripts/ci/container-packages.sh /in/dispofold.rpm xorg-x11-server-Xvfb xorg-x11-xauth dbus-daemon dbus-x11 jq ImageMagick >/dev/null
rpm -q dispofold
useradd -m tester
chmod 777 /out
su tester -c 'EXPECT_EDITION=installer /repo/scripts/desktop/selftest-package.sh /usr/bin/dispofold /out/selftest'
dnf remove -y -q dispofold >/dev/null
test ! -e /usr/bin/dispofold && echo "rpm removed"
