#!/usr/bin/env bash
# Tests scripts/release/check-release-packages.sh with the packages of a release: they pass, and each of these is
# refused for its reason: an rpm of the same name with other content (Release 99evil), the same even with its own
# SHA-256, an extra rpm next to it, a noarch rpm named x86_64 (with its own SHA-256), an extra deb, the amd64 deb
# named arm64 (with its own SHA-256), a missing SHA-256.
# Usage: scripts/release/test-release-packages.sh <version> <dir with the two deb and two rpm files>
# Needs: rpmbuild, dpkg-deb.
set -euo pipefail
V=${1:?version}
ASSETS=$(cd "${2:?assets dir}" && pwd)
HERE=$(cd "$(dirname "$0")" && pwd)
WORK=$(mktemp -d)
trap 'rm -rf "${WORK:?}"' EXIT
sum() { sha256sum "$1" | cut -d' ' -f1; }

# a package dispofold that is not the release's: <release> <arch> <out>
other_rpm() {
  mkdir -p "$WORK/rb/SPECS"
  printf '%s\n' "Name: dispofold" "Version: $V" "Release: $1" "Summary: test" "License: MIT" \
    "$([ "$2" = noarch ] && echo 'BuildArch: noarch')" "%description" "test" "%files" > "$WORK/rb/SPECS/p.spec"
  # shellcheck disable=SC2046 # no --target for noarch
  rpmbuild --quiet --define "_topdir $WORK/rb" $([ "$2" = noarch ] || echo --target "$2") -bb "$WORK/rb/SPECS/p.spec" \
    2> /dev/null
  cp "$(find "$WORK/rb/RPMS" -name "dispofold-$V-$1.$2.rpm")" "$3"
  rm -rf "$WORK/rb/RPMS"
}

# the directories as package-repo gets them, from <src>; the SHA-256 of the build jobs from the release's files
setup() {
  rm -rf "$WORK/c"
  mkdir -p "$WORK/c/debs" "$WORK/c/x86_64" "$WORK/c/aarch64"
  cp "$ASSETS/Dispofold-$V-linux-amd64.deb" "$ASSETS/Dispofold-$V-linux-arm64.deb" "$WORK/c/debs/"
  cp "$ASSETS/Dispofold-$V-linux-x86_64.rpm" "$WORK/c/x86_64/"
  cp "$ASSETS/Dispofold-$V-linux-aarch64.rpm" "$WORK/c/aarch64/"
  SHA256_DEB_AMD64=$(sum "$ASSETS/Dispofold-$V-linux-amd64.deb")
  SHA256_DEB_ARM64=$(sum "$ASSETS/Dispofold-$V-linux-arm64.deb")
  SHA256_RPM_X86_64=$(sum "$ASSETS/Dispofold-$V-linux-x86_64.rpm")
  SHA256_RPM_AARCH64=$(sum "$ASSETS/Dispofold-$V-linux-aarch64.rpm")
  export SHA256_DEB_AMD64 SHA256_DEB_ARM64 SHA256_RPM_X86_64 SHA256_RPM_AARCH64
}
check() { rm -rf "$WORK/out"; "$HERE/check-release-packages.sh" "$V" "$WORK/c/debs" "$WORK/c/x86_64" "$WORK/c/aarch64" "$WORK/out"; }
# refused <what> <pattern>
refused() {
  if check > "$WORK/log" 2>&1; then cat "$WORK/log"; echo "FAIL: $1 was accepted"; exit 1; fi
  grep -Eq "$2" "$WORK/log" || { cat "$WORK/log"; echo "FAIL: $1 refused for another reason"; exit 1; }
  echo "ok: $1 refused ($(tail -n 1 "$WORK/log"))"
}

setup
check > "$WORK/log" 2>&1 || { cat "$WORK/log"; echo "FAIL: the release's own packages were refused"; exit 1; }
[ "$(find "$WORK/out" -type f | wc -l)" = 4 ] || { ls "$WORK/out"; echo "FAIL: not the four packages"; exit 1; }
echo "ok: the release's packages pass"

other_rpm 99evil x86_64 "$WORK/evil.rpm"
other_rpm 1 noarch "$WORK/noarch.rpm"

setup; cp "$WORK/evil.rpm" "$WORK/c/x86_64/Dispofold-$V-linux-x86_64.rpm"
refused "an rpm of the same name with other content (Release 99evil)" 'SHA-256 differs'
setup; cp "$WORK/evil.rpm" "$WORK/c/x86_64/Dispofold-$V-linux-x86_64.rpm"; SHA256_RPM_X86_64=$(sum "$WORK/evil.rpm")
refused "the rpm with Release 99evil even with its own SHA-256" 'expected dispofold'
setup; cp "$WORK/evil.rpm" "$WORK/c/x86_64/extra.rpm"
refused "an extra rpm next to the release's" 'must hold exactly'
setup; cp "$WORK/noarch.rpm" "$WORK/c/x86_64/Dispofold-$V-linux-x86_64.rpm"; SHA256_RPM_X86_64=$(sum "$WORK/noarch.rpm")
refused "a noarch rpm named x86_64, with its own SHA-256" 'noarch, expected'
setup; cp "$ASSETS/Dispofold-$V-linux-amd64.deb" "$WORK/c/debs/Dispofold-$V-linux-evil.deb"
refused "an extra deb" 'must hold exactly'
setup; cp "$ASSETS/Dispofold-$V-linux-amd64.deb" "$WORK/c/debs/Dispofold-$V-linux-arm64.deb"
SHA256_DEB_ARM64=$(sum "$ASSETS/Dispofold-$V-linux-amd64.deb")
refused "the amd64 deb named arm64, with its own SHA-256" 'amd64, expected dispofold'
setup; SHA256_DEB_ARM64=
refused "a deb without the SHA-256 of its build job" 'job output empty'
