#!/usr/bin/env bash
# Tests unpack-app-tar.sh (the archive check of the release's update-bundle job) and copy-checked.sh (check, then
# copy, of its pages job): what they must refuse, and that they take only what was checked.
set -euo pipefail
HERE=$(cd "$(dirname "$0")" && pwd)
W=$(mktemp -d)
trap 'rm -rf "${W:?}"' EXIT
fail=0
ok() { echo "PASS  $1"; }
bad() { echo "FAIL  $1"; fail=1; }

# --- the archive of the app
mk() { # name, python statements that build the members with tarfile object "t"
  python3 -I -c 'import io, sys, tarfile
t = tarfile.open(sys.argv[1], "w")
def add(name, data=b"x", type=tarfile.REGTYPE, link=""):
    i = tarfile.TarInfo(name); i.type = type; i.linkname = link; i.mode = 0o755 if type == tarfile.DIRTYPE else 0o644
    i.size = len(data) if type == tarfile.REGTYPE else 0
    t.addfile(i, io.BytesIO(data) if type == tarfile.REGTYPE else None)
exec(sys.argv[2])
t.close()' "$W/$1.tar" "$2"
}
mk good 'add("quarkus-app", type=tarfile.DIRTYPE); add("quarkus-app/quarkus-run.jar"); add("dispofold-launcher.jar")'
mk absolute 'add("/etc/x")'
mk dotdot 'add("quarkus-app/../../x")'
mk symlink 'add("quarkus-app/l", type=tarfile.SYMTYPE, link="/etc")'
mk hardlink 'add("quarkus-app/a"); add("quarkus-app/h", type=tarfile.LNKTYPE, link="quarkus-app/a")'
mk toplevel 'add("evil/x")'
mk launcherdir 'add("dispofold-launcher.jar/x")'
mk lastbad 'add("quarkus-app/ok"); add("quarkus-app/ok2"); add("other")'
if "$HERE/unpack-app-tar.sh" "$W/good.tar" "$W/out-good" >/dev/null 2>&1 && [ -f "$W/out-good/quarkus-app/quarkus-run.jar" ] && [ -f "$W/out-good/dispofold-launcher.jar" ]; then
  ok "the app archive is unpacked"; else bad "the app archive is unpacked"; fi
for n in absolute dotdot symlink hardlink toplevel launcherdir lastbad; do
  if "$HERE/unpack-app-tar.sh" "$W/$n.tar" "$W/out-$n" >/dev/null 2>&1; then bad "archive refused: $n"
  elif [ -e "$W/out-$n" ]; then bad "archive refused before anything is unpacked: $n"
  else ok "archive refused, nothing unpacked: $n"; fi
done

# --- check, then copy
mkdir -p "$W/site/a" "$W/site/.hidden"
echo one > "$W/site/a/1.txt"; echo two > "$W/site/2.txt"
sum=$(cd "$W/site" && find . -type f -not -path '*/.*' -print0 | LC_ALL=C sort -z | xargs -0 sha256sum | sha256sum | cut -d' ' -f1)
echo secret > "$W/site/.hidden/x"; echo secret > "$W/site/.dot"; ln -s /etc/hostname "$W/site/link"
if "$HERE/copy-checked.sh" "$W/site" "$sum" "$W/into" >/dev/null 2>&1 && [ "$(cat "$W/into/a/1.txt")" = one ] && [ "$(cat "$W/into/2.txt")" = two ]; then
  ok "the checked files are copied"; else bad "the checked files are copied"; fi
if [ -e "$W/into/.hidden" ] || [ -e "$W/into/.dot" ] || [ -e "$W/into/link" ]; then bad "only the counted files are copied (hidden file or link came along)"
else ok "only the counted files are copied"; fi
if "$HERE/copy-checked.sh" "$W/site" "0000" "$W/never" >/dev/null 2>&1 || [ -e "$W/never" ]; then bad "a wrong sum copies nothing"; else ok "a wrong sum copies nothing"; fi
echo changed > "$W/site/2.txt"
if "$HERE/copy-checked.sh" "$W/site" "$sum" "$W/never2" >/dev/null 2>&1 || [ -e "$W/never2" ]; then bad "a changed file copies nothing"; else ok "a changed file copies nothing"; fi
echo extra > "$W/site/3.txt"
if "$HERE/copy-checked.sh" "$W/site" "$sum" "$W/never3" >/dev/null 2>&1 || [ -e "$W/never3" ]; then bad "an added file copies nothing"; else ok "an added file copies nothing"; fi
[ "$fail" = 0 ] && echo "test-unpack-and-copy: OK" || { echo "test-unpack-and-copy: FAILED"; exit 1; }
