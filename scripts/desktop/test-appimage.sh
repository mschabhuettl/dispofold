#!/usr/bin/env bash
# Tests an AppImage (docs/release.md, "AppImage"): its version file, then the window self-test of
# scripts/desktop/selftest-package.sh. Without FUSE with APPIMAGE_EXTRACT_AND_RUN=1 (the AppImage unpacks itself
# instead of mounting); with --fuse the usual start, mounted over FUSE 3 (fusermount3, /dev/fuse) without libfuse 2.
# On this machine, or with <image> in a container of that distribution that has no WebKitGTK and no GTK (there first
# the usual start without FUSE, which the runtime stops with its message),
# only what the test needs (X server stand-in, D-Bus, jq) and what a desktop has anyway: the libraries the AppImage
# leaves to the system on purpose (OpenGL/EGL, X11, fontconfig, freetype, harfbuzz; the exclude list of
# linuxdeploy), with Mesa and a font. Before the window starts, every library the program needs must be found.
# On this machine also the browser mode (--browser): the system's browser, here a script given as BROWSER, gets no
# variable of the AppImage's GTK/GIO setup, no value inside the AppImage, the user's own LD_LIBRARY_PATH entry, and
# as its working folder the folder the AppImage was started from (mounted) or the home folder (unpacked). EGL and OpenGL ES, which the window opens only at
# run time and only over DMA-BUF (with a GPU), on this machine in two runs, GLES=without and GLES=with in the
# environment: without libGLESv2.so.2 the window self-test (software rendering) and the browser mode, and before the
# window over DMA-BUF (WEBKIT_DISABLE_DMABUF_RENDERER=0) the program names the package; with it the window over DMA-BUF
# (EGL of Mesa on the X server stand-in) and the browser mode. Without it also the start as from the menu: the
# notice is a dialog, after Enter the start goes on.
# Usage: [GLES=without|with] scripts/desktop/test-appimage.sh <AppImage> <version> <out-dir> [<image>|--fuse]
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

# EGL and OpenGL ES, which libepoxy in the AppImage opens at run time (no ldd finds them missing): there, with the
# package that has them (the names of the lists below and of the program's message)
gl_found() {
  local libs lib path
  libs=$(ldconfig -p)
  for lib in libEGL.so.1 libGLESv2.so.2; do
    path=$(awk -v l="$lib" '$1 == l {print $NF; exit}' <<<"$libs")
    [ -n "$path" ] || { echo "$lib missing: not what a desktop has"; exit 1; }
    path=$(realpath "$path")
    if command -v dpkg > /dev/null; then
      echo "$lib: $(dpkg -S "${path##*/}" | head -n 1)"
    else
      echo "$lib: $(rpm -qf "$path")"
    fi
  done
  # shellcheck source=/dev/null
  (. /etc/os-release && echo "os-release: ID=$ID ID_LIKE=${ID_LIKE:-}")
}

# gles [present|absent]: libGLESv2.so.2 on this machine as the run wants it
gles() {
  local libs
  libs=$(ldconfig -p)
  case "$1" in
    absent)
      if grep -q 'libGLESv2\.so\.2 ' <<<"$libs"; then echo "libGLESv2.so.2 is there: not a run without it"; exit 1; fi
      ;;
    present) grep -q 'libGLESv2\.so\.2 ' <<<"$libs" || { echo "no libGLESv2.so.2: not a run with it"; exit 1; } ;;
  esac
}

# gles_missing [VAR=value...]: without libGLESv2.so.2, before the window over DMA-BUF (as with a GPU), the program
# names the library and the package (this machine: Ubuntu) on stderr and still tries to start; the window itself then
# fails without the library, so its exit code says nothing here
gles_missing() {
  local dir code=0
  dir=$(mktemp -d)
  env "$@" HOME="$dir" WEBKIT_DISABLE_DMABUF_RENDERER=0 timeout 120 dbus-run-session -- xvfb-run -a \
    "$IMG" --selftest "$dir/selftest.json" --data "$dir/data" > "$dir/log" 2>&1 || code=$?
  if ! grep -q '^dispofold: ' "$dir/log" || ! grep -qF 'libGLESv2.so.2' "$dir/log" ||
    ! grep -qF 'das Paket libgles2 installieren' "$dir/log" || ! grep -qF 'Dispofold versucht trotzdem zu starten.' "$dir/log"; then
    echo "without libGLESv2.so.2: no message with the library and the package libgles2 (exit code $code)"
    tail -n 40 "$dir/log"
    exit 1
  fi
  echo "without libGLESv2.so.2: before the window over DMA-BUF the program names the package libgles2:"
  grep -F 'dispofold: ' "$dir/log"
  echo "exit code $code"
  rm -rf "${dir:?}"
}

# gles_dialog [VAR=value...]: the same as a user starts it (no --selftest): the notice is also a dialog "Dispofold"
# (a GTK message dialog) before the window; the start waits for it, goes on after Enter, and then ends at the missing
# library (libepoxy aborts), as expected without it: not with 0, the code itself is not checked (unpacked, the
# runtime gives 127 for a program ended by a signal). Needs xdotool and xprop.
gles_dialog() {
  local dir disp xvfb pid win name type code=0
  dir=$(mktemp -d)
  Xvfb -displayfd 3 -screen 0 1280x800x24 3> "$dir/display" 2> "$dir/xvfb.log" &
  xvfb=$!
  for _ in $(seq 50); do [ -s "$dir/display" ] && break; sleep 0.1; done
  disp=:$(cat "$dir/display")
  (cd "$dir" && exec setsid env "$@" HOME="$dir" DISPLAY="$disp" WEBKIT_DISABLE_DMABUF_RENDERER=0 \
    dbus-run-session -- "$IMG" --data "$dir/data" > "$dir/log" 2>&1) &
  pid=$!
  bad() {
    echo "dialog without libGLESv2.so.2: $*"; tail -n 40 "$dir/log"
    kill -TERM -- "-$pid" "$xvfb" 2> /dev/null || true
    exit 1
  }
  win=$(DISPLAY=$disp timeout 60 xdotool search --sync --onlyvisible --name '^Dispofold$' | head -n 1) || win=
  [ -n "$win" ] || bad "no window Dispofold within 60 s"
  name=$(DISPLAY=$disp xdotool getwindowname "$win")
  type=$(DISPLAY=$disp xprop -id "$win" _NET_WM_WINDOW_TYPE)
  [[ $type == *_NET_WM_WINDOW_TYPE_DIALOG* ]] || bad "the window Dispofold is not a dialog ($type)"
  grep -qF 'das Paket libgles2 installieren' "$dir/log" || bad "the dialog without the notice on stderr"
  sleep 3 # the start waits while the dialog is open
  if grep -qF "Couldn't open libGLESv2.so.2" "$dir/log"; then bad "the start went on with the dialog still open"; fi
  DISPLAY=$disp xdotool windowfocus "$win" key Return
  for _ in $(seq 120); do grep -qF "Couldn't open libGLESv2.so.2" "$dir/log" && break; sleep 0.5; done
  grep -qF "Couldn't open libGLESv2.so.2" "$dir/log" || bad "after Enter the start did not go on to the window"
  for _ in $(seq 60); do kill -0 "$pid" 2> /dev/null || break; sleep 0.5; done
  kill -0 "$pid" 2> /dev/null && bad "the program still runs without the library"
  wait "$pid" || code=$?
  [ "$code" != 0 ] || bad "the program ended with 0 without the library"
  kill "$xvfb"
  echo "without libGLESv2.so.2: the dialog before the window, Enter, then the start went on and ended at the missing" \
    "library. Window name: $name; $type; the notice and the line after Enter:"
  grep -F -e 'dispofold: ' -e "Couldn't open libGLESv2.so.2" "$dir/log"
  echo "exit code $code"
  rm -rf "${dir:?}"
}

# plain_start: the usual start (no APPIMAGE_EXTRACT_AND_RUN) where FUSE is missing, as in a container (no /dev/fuse):
# the runtime of the AppImage stops with its message, which docs/betrieb.md names, and the program does not start
plain_start() {
  local out code=0 tools='' t
  [ ! -c /dev/fuse ] || { echo "/dev/fuse is there: not a start without FUSE"; exit 1; }
  for t in fusermount fusermount3; do if command -v "$t" > /dev/null; then tools+=" $t"; fi; done
  out=$(env -u APPIMAGE_EXTRACT_AND_RUN timeout 60 "$IMG" 2>&1) || code=$?
  if [ "$code" = 0 ] || ! grep -qF 'Cannot mount AppImage, please check your FUSE setup.' <<<"$out"; then
    echo "without FUSE the usual start does not stop with the runtime's message (exit code $code):"; echo "$out"
    exit 1
  fi
  echo "without FUSE (no /dev/fuse, fusermount:${tools:- none}) the usual start stops with the runtime's message:"
  echo "$out"
  echo "exit code $code"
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

# browser_mode [VAR=value...]: --browser with BROWSER set to a script that records its environment and folder
browser_mode() {
  local dir pid appdir want where
  dir=$(mktemp -d)
  mkdir "$dir/start" "$dir/home"
  # the parent of the browser is the program: its APPDIR is where the AppImage is unpacked or mounted
  cat > "$dir/browser.sh" <<SH
#!/bin/sh
tr '\\0' '\\n' < /proc/\$PPID/environ | sed -n 's/^APPDIR=//p' > "$dir/appdir.txt"
readlink /proc/\$PPID/cwd > "$dir/program-cwd.txt"
env > "$dir/env.txt.part"
pwd > "$dir/pwd.txt"
mv "$dir/env.txt.part" "$dir/env.txt"
SH
  chmod +x "$dir/browser.sh"
  # a session bus as on a desktop: the program's single-instance check needs one (as in check-browser-mode.sh)
  (cd "$dir/start" && exec setsid env "$@" HOME="$dir/home" BROWSER="$dir/browser.sh" \
    LD_LIBRARY_PATH=/opt/own-lib dbus-run-session -- xvfb-run -a "$IMG" --browser > "$dir/log" 2>&1) &
  pid=$!
  for _ in $(seq 360); do [ -f "$dir/env.txt" ] && break; sleep 0.5; done
  if [ ! -f "$dir/env.txt" ]; then # what hangs: the processes of the run, the program's threads, xdg-settings alone
    {
      echo "--- processes of the run"
      ps -o pid,ppid,stat,etimes,wchan:32,args -s "$pid" || true
      for p in $(pgrep -s "$pid" -x dispofold); do
        echo "--- threads of dispofold $p"
        for t in /proc/"$p"/task/*; do echo "$(cat "$t/comm") $(cat "$t/wchan" 2> /dev/null)"; done
      done
      echo "--- xdg-settings get default-web-browser with this BROWSER and HOME"
      start=$(date +%s)
      timeout 30 env HOME="$dir/home" BROWSER="$dir/browser.sh" xdg-settings get default-web-browser && rc=0 || rc=$?
      echo "exit $rc after $(($(date +%s) - start)) s"
    } > "$dir/diag" 2>&1
  fi
  kill -TERM -- "-$pid" 2> /dev/null || true
  wait "$pid" 2> /dev/null || true
  bad() { echo "browser mode: $*"; tail -n 40 "$dir/log"; [ ! -f "$dir/diag" ] || cat "$dir/diag"; exit 1; }
  [ -f "$dir/env.txt" ] || bad "the browser was not started within 180 s"
  appdir=$(cat "$dir/appdir.txt")
  [ -n "$appdir" ] || bad "the program has no APPDIR"
  if grep -E '^(GTK_PATH|GTK_EXE_PREFIX|GTK_IM_MODULE_FILE|GIO_MODULE_DIR|GSETTINGS_SCHEMA_DIR|GDK_PIXBUF_MODULE_FILE|GTK_DATA_PREFIX|GI_TYPELIB_PATH)=' \
    "$dir/env.txt"; then bad "variables of the AppImage's GTK/GIO setup reach the browser"; fi
  if grep -F "$appdir" "$dir/env.txt"; then bad "values inside the AppImage ($appdir) reach the browser"; fi
  if grep -E '^GTK_THEME=Adwaita:' "$dir/env.txt"; then bad "the GTK_THEME of the AppImage reaches the browser"; fi
  grep -q '^APPIMAGE=' "$dir/env.txt" || bad "APPIMAGE is gone"
  grep -Eq '^LD_LIBRARY_PATH=(.*:)?/opt/own-lib(:.*)?$' "$dir/env.txt" || bad "the user's LD_LIBRARY_PATH entry is gone"
  # mounted, the folder the AppImage was started from (OWD); unpacked there is no OWD and the program runs in the
  # unpacked image (AppRun changes to it), so the home folder
  want=$dir/start where="the start folder"
  if [[ " $* " == *" APPIMAGE_EXTRACT_AND_RUN=1 "* ]]; then want=$dir/home where="the home folder"; fi
  [ "$(cat "$dir/pwd.txt")" = "$want" ] ||
    bad "working folder $(cat "$dir/pwd.txt"), not $where (the program's: $(cat "$dir/program-cwd.txt"))"
  echo "browser mode: the system's browser starts outside the AppImage's setup (APPDIR $appdir), in $where" \
    "(the program's: $(cat "$dir/program-cwd.txt"))"
  rm -rf "${dir:?}"
}

if [ "$IMAGE" = --inside ]; then # in the container, after the packages
  no_fuse webkit
  plain_start
  libs_found
  gl_found
  EXPECT_EDITION=appimage APPIMAGE_EXTRACT_AND_RUN=1 "$ROOT/scripts/desktop/selftest-package.sh" "$IMG" "$OUT"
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
    run=(-u APPIMAGE_EXTRACT_AND_RUN)
  else
    run=(APPIMAGE_EXTRACT_AND_RUN=1)
  fi
  case "${GLES:-}" in
    without)
      gles absent
      env "${run[@]}" EXPECT_EDITION=appimage "$ROOT/scripts/desktop/selftest-package.sh" "$IMG" "$OUT"
      gles_missing "${run[@]}"
      gles_dialog "${run[@]}"
      ;;
    with)
      gles present
      env "${run[@]}" WEBKIT_DISABLE_DMABUF_RENDERER=0 EXPECT_EDITION=appimage \
        "$ROOT/scripts/desktop/selftest-package.sh" "$IMG" "$OUT"
      ;;
    *) echo "GLES=without or GLES=with on this machine"; exit 1 ;;
  esac
  browser_mode "${run[@]}"
  exit 0
fi

# what a desktop system has and the AppImage leaves to it (see the top); the same lists are in docs/betrieb.md,
# "Linux: AppImage"
DESKTOP_DEB="libegl1 libgles2 libgl1 libgl1-mesa-dri libgbm1 libdrm2 libx11-6 libx11-xcb1 libxcb1 libsm6 libice6 libexpat1"
DESKTOP_DEB+=" libfontconfig1 libfreetype6 libharfbuzz0b libfribidi0"
DESKTOP_FEDORA="mesa-libEGL libglvnd-gles mesa-libGL mesa-dri-drivers mesa-libgbm libdrm libX11 libX11-xcb libxcb libSM libICE expat"
DESKTOP_FEDORA+=" fontconfig freetype harfbuzz fribidi"
DESKTOP_SUSE="Mesa-libEGL1 libglvnd Mesa-libGL1 Mesa-dri libgbm1 libdrm2 libX11-6 libX11-xcb1 libxcb1 libSM6 libICE6 libexpat1"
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
