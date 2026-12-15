#!/usr/bin/env bash
# Checks the packages of a release before the job package-repo signs them (docs/release.md, "Paketquellen"): each
# directory must hold exactly the one file of its kind, named for <version>, with the SHA-256 that its build job
# gave as a job output (not a list from the same artefact or the draft, which any job of the run can change), and
# with the identity it must have: deb Package/Version/Architecture, rpm Name/Version/Release/Arch. The four files
# go to <out-dir>, the rpm files still unsigned.
# Usage: scripts/release/check-release-packages.sh <version> <deb-dir> <rpm-x86_64-dir> <rpm-aarch64-dir> <out-dir>
# Environment: SHA256_DEB_AMD64, SHA256_DEB_ARM64, SHA256_RPM_X86_64, SHA256_RPM_AARCH64. Needs: dpkg-deb, rpm.
set -euo pipefail
VERSION=${1:?version}
DEBS=${2:?deb dir}
RPM_X86_64=${3:?rpm x86_64 dir}
RPM_AARCH64=${4:?rpm aarch64 dir}
OUT=${5:?output dir}
fail() { echo "release packages: $*" >&2; exit 1; }

# only <file> in <dir>
only() {
  local dir=$1 want=$2 got
  [ -d "$dir" ] || fail "$dir is missing (did the build job hand its artefact over?)"
  got=$(cd "$dir" && find . -mindepth 1 -printf '%P\n' | sort)
  [ "$got" = "$want" ] || fail "$dir must hold exactly $want, it holds: ${got//$'\n'/ }"
}
# <file> <expected sha256> <what>
sha() {
  [[ "$2" =~ ^[0-9a-f]{64}$ ]] || fail "no SHA-256 of the build job for $3 (job output empty)"
  [ "$(sha256sum "$1" | cut -d' ' -f1)" = "$2" ] || fail "$1 is not the $3 its build job made (SHA-256 differs)"
}

only "$DEBS" "$(printf '%s\n' "Dispofold-$VERSION-linux-amd64.deb" "Dispofold-$VERSION-linux-arm64.deb")"
only "$RPM_X86_64" "Dispofold-$VERSION-linux-x86_64.rpm"
only "$RPM_AARCH64" "Dispofold-$VERSION-linux-aarch64.rpm"
mkdir -p "$OUT"
for arch in amd64 arm64; do
  f=$DEBS/Dispofold-$VERSION-linux-$arch.deb
  expected=SHA256_DEB_${arch^^}
  sha "$f" "${!expected:-}" "deb ($arch)"
  id="$(dpkg-deb -f "$f" Package) $(dpkg-deb -f "$f" Version) $(dpkg-deb -f "$f" Architecture)"
  [ "$id" = "dispofold $VERSION $arch" ] || fail "$f: $id, expected dispofold $VERSION $arch"
  cp "$f" "$OUT/"
done
for arch in x86_64 aarch64; do
  dir=RPM_${arch^^}
  f=${!dir}/Dispofold-$VERSION-linux-$arch.rpm
  expected=SHA256_RPM_${arch^^}
  sha "$f" "${!expected:-}" "rpm ($arch)"
  id=$(rpm -qp --nosignature --qf '%{NAME} %{VERSION} %{RELEASE} %{ARCH}' "$f" 2>/dev/null) || fail "$f is no readable rpm"
  [ "$id" = "dispofold $VERSION 1 $arch" ] || fail "$f: $id, expected dispofold $VERSION 1 $arch"
  cp "$f" "$OUT/"
done
echo "release packages: the two deb and two rpm files of $VERSION, as their build jobs made them"
