#!/usr/bin/env bash
# Tests an AppImage (docs/release.md, "AppImage"): its version file, then the window self-test of
# scripts/desktop/selftest-package.sh. Without FUSE with APPIMAGE_EXTRACT_AND_RUN=1 (the AppImage unpacks itself
# instead of mounting); with --fuse the usual start, mounted over FUSE 3 (fusermount3, /dev/fuse) without libfuse 2.
# On this machine, or with <image> in a container of that distribution that has no WebKitGTK and no GTK,
# only what the test needs (X server stand-in, D-Bus, jq) and what a desktop has anyway: the libraries the AppImage
# leaves to the system on purpose (OpenGL/EGL, X11, fontconfig, freetype, harfbuzz; the exclude list of
# linuxdeploy), with Mesa and a font. Before the window starts, every library the program needs must be found.
# Usage: scripts/desktop/test-appimage.sh <AppImage> <version> <out-dir> [<image>|--fuse]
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

# every library of the program and of the libraries in the AppImage is found, with the AppImage's own library
# folders on the search path as its start sets them (libjvm.so: the Java runtime loads its own)
libs_found() {
  local work root dirs missing
  work=$(mktemp -d)
  (cd "$work" && "$IMG" --appimage-extract > /dev/null)
  root=$work/squashfs-root
  dirs=$(find "$root/usr/lib" -path "$root/usr/lib/Dispofold" -prune -o -name '*.so*' -printf '%h\n' | sort -u | paste -sd:)
  missing=$(find "$root/usr/bin" "$root/usr/lib" -path "$root/usr/lib/Dispofold" -prune -o \
    -type f \( -name '*.so*' -o -perm -u+x \) -print0 | { LD_LIBRARY_PATH=$dirs xargs -0 ldd 2>/dev/null || true; } |
    awk '/not found/ && $1 != "libjvm.so" {print $1}' | sort -u)
  rm -rf "${work:?}"
  [ -z "$missing" ] || { echo "libraries the system must have, missing here: ${missing//$'\n'/ }"; exit 1; }
}

# the AppImage mounts itself over FUSE (no libfuse.so.2 here), read-only
fuse_mount() {
  local log pid mnt
  [ -c /dev/fuse ] || { echo "no /dev/fuse: not a test with FUSE"; exit 1; }
  command -v fusermount3 > /dev/null || { echo "no fusermount3"; exit 1; }
  log=$(mktemp)
  "$IMG" --appimage-mount > "$log" &
  pid=$!
  for _ in $(seq 100); do [ -s "$log" ] && break; sleep 0.2; done
  mnt=$(head -n 1 "$log")
  grep -q " $mnt fuse" /proc/mounts || { echo "the AppImage is not mounted over FUSE: $(cat "$log")"; exit 1; }
  if touch "$mnt/write-test" 2> /dev/null; then echo "the mount of the AppImage is writable"; exit 1; fi
  kill "$pid"
  wait "$pid" || true
  rm -f "$log"
  echo "AppImage mounted over FUSE 3 at $mnt, read-only"
}

if [ "$IMAGE" = --inside ]; then # in the container, after the packages
  no_fuse webkit
  libs_found
  APPIMAGE_EXTRACT_AND_RUN=1 "$ROOT/scripts/desktop/selftest-package.sh" "$IMG" "$OUT"
  exit 0
fi

if [ -z "$IMAGE" ] || [ "$IMAGE" = --fuse ]; then
  no_fuse
  WORK=$(mktemp -d)
  trap 'rm -rf "${WORK:?}"' EXIT
  (cd "$WORK" && "$IMG" --appimage-extract > /dev/null)
  got=$(jq -r .version "$(find "$WORK/squashfs-root" -path '*/app/bundle.json' | head -n 1)")
  [ "$got" = "$VERSION" ] || { echo "the AppImage holds version $got, not $VERSION"; exit 1; }
  echo "AppImage $VERSION, $(du -m "$IMG" | cut -f1) MB, no libfuse.so.2 on this machine"
  libs_found
  if [ "$IMAGE" = --fuse ]; then
    fuse_mount
    env -u APPIMAGE_EXTRACT_AND_RUN "$ROOT/scripts/desktop/selftest-package.sh" "$IMG" "$OUT"
  else
    APPIMAGE_EXTRACT_AND_RUN=1 "$ROOT/scripts/desktop/selftest-package.sh" "$IMG" "$OUT"
  fi
  exit 0
fi

# what a desktop system has and the AppImage leaves to it (see the top); the same lists are in docs/betrieb.md,
# "Linux: AppImage"
DESKTOP_DEB="libegl1 libgl1 libgl1-mesa-dri libgbm1 libdrm2 libx11-6 libx11-xcb1 libxcb1 libsm6 libice6 libexpat1"
DESKTOP_DEB+=" libfontconfig1 libfreetype6 libharfbuzz0b libfribidi0"
DESKTOP_FEDORA="mesa-libEGL mesa-libGL mesa-dri-drivers mesa-libgbm libdrm libX11 libX11-xcb libxcb libSM libICE expat"
DESKTOP_FEDORA+=" fontconfig freetype harfbuzz fribidi"
DESKTOP_SUSE="Mesa-libEGL1 Mesa-libGL1 Mesa-dri libgbm1 libdrm2 libX11-6 libX11-xcb1 libxcb1 libSM6 libICE6 libexpat1"
DESKTOP_SUSE+=" fontconfig libfreetype6 libharfbuzz0 libfribidi0 libcom_err2"
case "$IMAGE" in
  debian* | ubuntu*) deps="apt-get update -qq && DEBIAN_FRONTEND=noninteractive apt-get install -y -qq \
      --no-install-recommends xvfb xauth dbus jq fonts-dejavu-core $DESKTOP_DEB > /dev/null" ;;
  fedora*) deps="dnf -y -q install xorg-x11-server-Xvfb xorg-x11-xauth util-linux findutils dbus-daemon jq \
      dejavu-sans-fonts $DESKTOP_FEDORA > /dev/null" ;;
  opensuse*) deps="zypper -n -q install --no-recommends xvfb-run xauth /usr/bin/dbus-run-session findutils jq \
      dejavu-fonts $DESKTOP_SUSE > /dev/null" ;;
  *) echo "unknown image $IMAGE"; exit 1 ;;
esac
docker run --rm -v "$ROOT:/src:ro" -v "$IMG:/opt/Dispofold.AppImage:ro" -v "$OUT:/out" "$IMAGE" bash -c \
  "set -euo pipefail; $deps; /src/scripts/desktop/test-appimage.sh /opt/Dispofold.AppImage $VERSION /out --inside"
echo "AppImage self-test passed in $IMAGE"
