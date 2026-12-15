#!/usr/bin/env bash
# Tests an AppImage without FUSE (docs/release.md, "AppImage"): its version file, then the window self-test of
# scripts/desktop/selftest-package.sh with APPIMAGE_EXTRACT_AND_RUN=1 (the AppImage unpacks itself instead of
# mounting). On this machine, or with <image> in a container of that distribution that has no WebKitGTK and no GTK,
# only what the test needs (X server stand-in, D-Bus, jq) and what a desktop has anyway (Mesa, a font).
# Usage: scripts/desktop/test-appimage.sh <AppImage> <version> <out-dir> [<image>]
#   (--inside in place of <image> is the part that runs in the container)
set -euo pipefail
IMG=$(realpath "${1:?AppImage}")
VERSION=${2:?version}
OUT=${3:?output directory}
IMAGE=${4:-}
ROOT=$(cd "$(dirname "$0")/../.." && pwd)
mkdir -p "$OUT"
OUT=$(realpath "$OUT")
# the library list is read first: grep -q in a pipe would end ldconfig early (a failed pipe under pipefail)
no_fuse() {
  local libs
  libs=$(ldconfig -p)
  if grep -q 'libfuse\.so\.2' <<<"$libs"; then echo "libfuse.so.2 is there: not a test without FUSE"; exit 1; fi
  if [ -n "${1:-}" ] && grep -q 'libwebkit2gtk-4\.1' <<<"$libs"; then
    echo "WebKitGTK is installed: not a test of the AppImage alone"; exit 1
  fi
}

if [ "$IMAGE" = --inside ]; then # in the container, after the packages
  no_fuse webkit
  APPIMAGE_EXTRACT_AND_RUN=1 "$ROOT/scripts/desktop/selftest-package.sh" "$IMG" "$OUT"
  exit 0
fi

if [ -z "$IMAGE" ]; then
  no_fuse
  WORK=$(mktemp -d)
  trap 'rm -rf "${WORK:?}"' EXIT
  (cd "$WORK" && "$IMG" --appimage-extract > /dev/null)
  got=$(jq -r .version "$(find "$WORK/squashfs-root" -path '*/app/bundle.json' | head -n 1)")
  [ "$got" = "$VERSION" ] || { echo "the AppImage holds version $got, not $VERSION"; exit 1; }
  echo "AppImage $VERSION, $(du -m "$IMG" | cut -f1) MB, no libfuse.so.2 on this machine"
  APPIMAGE_EXTRACT_AND_RUN=1 "$ROOT/scripts/desktop/selftest-package.sh" "$IMG" "$OUT"
  exit 0
fi

case "$IMAGE" in
  debian* | ubuntu*) deps='apt-get update -qq && DEBIAN_FRONTEND=noninteractive apt-get install -y -qq \
      --no-install-recommends xvfb xauth dbus jq libegl1 libgl1-mesa-dri fonts-dejavu-core > /dev/null' ;;
  fedora*) deps='dnf -y -q install xorg-x11-server-Xvfb xorg-x11-xauth util-linux dbus-daemon jq mesa-dri-drivers \
      mesa-libEGL dejavu-sans-fonts > /dev/null' ;;
  opensuse*) deps='zypper -n -q install --no-recommends xvfb-run xauth dbus-1 jq Mesa-dri Mesa-libEGL1 dejavu-fonts \
      > /dev/null' ;;
  *) echo "unknown image $IMAGE"; exit 1 ;;
esac
docker run --rm -v "$ROOT:/src:ro" -v "$IMG:/opt/Dispofold.AppImage:ro" -v "$OUT:/out" "$IMAGE" bash -c \
  "set -euo pipefail; $deps; /src/scripts/desktop/test-appimage.sh /opt/Dispofold.AppImage $VERSION /out --inside"
echo "AppImage self-test passed in $IMAGE"
