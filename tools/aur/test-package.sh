#!/usr/bin/env bash
# Tests the AUR package packaging/aur/dispofold-bin/ in a clean Arch Linux container: makepkg -s as an unprivileged
# build user (the deb comes from the release the PKGBUILD names), namcap on PKGBUILD and package, install with
# pacman, the program's self-test (scripts/desktop/selftest-package.sh: window, launcher, Java runtime and backend,
# demo data, plan, export, quit) under strace, so that every network connection is listed, then removal. Fails when
# the self-test fails, when the program connects anywhere but the loopback, or when removal leaves files behind.
# Usage: tools/aur/test-package.sh <out-dir> [<image>]   (image default archlinux:latest; for aarch64 an Arch Linux
#        ARM image with --platform, see TEST_PLATFORM)
# Writes into <out-dir>: test.log, namcap.txt, connect.txt, selftest.json and the built package.
# Needs: docker. TEST_PLATFORM=linux/arm64 runs the image under emulation.
set -euo pipefail
if [ "${1:-}" != --inside ]; then
  OUT=${1:?output directory}
  IMAGE=${2:-archlinux:latest}
  ROOT=$(cd "$(dirname "$0")/../.." && pwd)
  mkdir -p "$OUT"
  OUT=$(cd "$OUT" && pwd)
  docker run --rm ${TEST_PLATFORM:+--platform "$TEST_PLATFORM" -e TEST_PLATFORM} -v "$ROOT:/repo:ro" -v "$OUT:/out" "$IMAGE" \
    bash /repo/tools/aur/test-package.sh --inside 2>&1 | tee "$OUT/test.log"
  exit "${PIPESTATUS[0]}"
fi

step() { echo; echo "== $*"; }
# what the system holds outside the build user's home and the package manager's own records; the MIME caches of
# desktop-file-utils' pacman hook are left out (created for the first desktop file, checked separately below)
snapshot() {
  find /usr /etc /opt /var -xdev -path /var/lib/pacman -prune -o -path /var/cache -prune -o -path /var/log -prune \
    -o -path /var/tmp -prune -o -path /etc/ld.so.cache -prune -o -path /usr/share/applications/mimeinfo.cache -prune \
    -o -path /usr/share/applications/intent.cache -prune -o -print 2>/dev/null | sort
}

step "system: $(uname -m), $(grep -m1 PRETTY_NAME /etc/os-release)"
# Under qemu emulation pacman's Landlock sandbox is not available, and sudo cannot become root (binfmt without the
# credentials flag): then root installs the dependencies before makepkg -s, which then has nothing left to install.
# Landlock is also refused in some container runtimes (the Arch Linux ARM image on an arm runner): no sandbox then
sed -i '/^\[options\]/a DisableSandbox' /etc/pacman.conf
if [ -n "${TEST_PLATFORM:-}" ]; then
  pacman -Sy --noconfirm --needed --asdeps $(sed -n 's/^\tdepends = //p' /repo/packaging/aur/dispofold-bin/.SRCINFO) >/dev/null
fi
pacman -Syu --noconfirm --needed base-devel namcap >/dev/null
useradd -m build
echo 'build ALL=(root) NOPASSWD: /usr/bin/pacman' > /etc/sudoers.d/build
cp -r /repo/packaging/aur/dispofold-bin /home/build/pkg
chown -R build: /home/build/pkg

step "makepkg -s (as the user build)"
su build -c 'cd ~/pkg && makepkg -s --noconfirm'
PKG=$(ls /home/build/pkg/dispofold-bin-*.pkg.tar.*)
cp "$PKG" /out/

step "namcap"
cd /home/build/pkg
{ echo "\$ namcap PKGBUILD"; namcap PKGBUILD; echo "\$ namcap $(basename "$PKG")"; namcap "$PKG"; } | tee /out/namcap.txt

step "tools for the self-test (not part of the package)"
[ -n "${TEST_PLATFORM:-}" ] || pacman -S --noconfirm --needed xorg-server-xvfb xorg-xauth dbus jq strace >/dev/null
snapshot > /tmp/before.txt

step "pacman -U"
pacman -U --noconfirm "$PKG"
pacman -Qi dispofold-bin | grep -E '^(Name|Version|Architecture|Depends On|Installed Size)'
pacman -Qkk dispofold-bin
test "$(cat /usr/lib/Dispofold/PACKAGE_MANAGER)" = 'yay -Syu dispofold-bin'
test -f /usr/share/licenses/dispofold-bin/LICENSE

if [ -n "${TEST_PLATFORM:-}" ]; then
  # qemu user emulation runs no strace (ptrace) and is too slow for the window: build, install and removal only
  echo; echo "== self-test skipped under emulation"
else
step "self-test under strace (every connect of the program and its children)"
chmod 777 /out
# the package is a published release, which may be older than the second run of the self-test (FRESH_RESTORE); the
# marker file of the PKGBUILD makes it the edition packageManager
su build -c 'FRESH_RESTORE=if-saved EXPECT_EDITION=packageManager strace -f -qq -e trace=connect -o /out/connect.txt /repo/scripts/desktop/selftest-package.sh /usr/bin/dispofold /tmp/selftest' \
  || { echo "self-test FAILED"; exit 1; }
cp /tmp/selftest/selftest.json /out/
jq -e '.steps[] | select(.name == "update question") | .detail | startswith("package manager: not asked")' \
  /out/selftest.json >/dev/null || { echo "the program asked about updates or is not in package mode"; exit 1; }
echo "update question: $(jq -r '.steps[] | select(.name == "update question") | .detail' /out/selftest.json)"
# Internet connections are AF_INET or AF_INET6; allowed are only the loopback addresses.
loopback='inet_addr\("127\.|inet_pton\(AF_INET6, "::1"|"::ffff:127\.'
outside=$(grep -E 'sa_family=AF_INET6?' /out/connect.txt | grep -v -E "$loopback" || true)
inside=$(grep -E 'sa_family=AF_INET6?' /out/connect.txt | grep -c -E "$loopback" || true)
echo "connect calls: $(grep -c 'connect(' /out/connect.txt), to the loopback: $inside, to the internet: $(printf '%s' "$outside" | grep -c . || true)"
# the window talks to its backend over the loopback: without one such call the list is no proof
[ "$inside" -gt 0 ] || { echo "no connect to the loopback listed: strace did not see the program"; exit 1; }
[ -z "$outside" ] || { echo "$outside"; echo "the program connected outside the loopback"; exit 1; }
fi

step "pacman -R"
pacman -R --noconfirm dispofold-bin
snapshot > /tmp/after.txt
if ! diff /tmp/before.txt /tmp/after.txt; then
  echo "removal left files behind (> new, < gone)"; exit 1
fi
if grep -i -l dispofold /usr/share/applications/*.cache /usr/share/icons/hicolor/icon-theme.cache 2>/dev/null; then
  echo "a system cache still names Dispofold"; exit 1
fi
echo "nothing left behind, no system cache names Dispofold"
step "OK"
