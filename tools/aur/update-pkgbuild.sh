#!/usr/bin/env bash
# Points the AUR package packaging/aur/dispofold-bin/ at a published release: pkgver, pkgrel=1, the SHA-256 sums of
# the two Linux deb files (taken from the release's SHA256SUMS files) and .SRCINFO to match. Run it after every
# release (docs/release.md), then commit both files; the AUR gets the same two files.
# Usage: tools/aur/update-pkgbuild.sh <version>   (0.45.0 or v0.45.0)
# Needs: curl. Where makepkg exists (Arch), .SRCINFO is also compared with makepkg --printsrcinfo.
set -euo pipefail
VERSION=${1:?version, e.g. 0.45.0}
VERSION=${VERSION#v}
[[ $VERSION =~ ^[0-9]+\.[0-9]+\.[0-9]+$ ]] || { echo "not a version: $VERSION"; exit 1; }
DIR=$(cd "$(dirname "$0")/../../packaging/aur/dispofold-bin" && pwd)
BASE=https://github.com/mschabhuettl/dispofold/releases/download/v$VERSION

# sum <SHA256SUMS file of the release> <file name>
sum() {
  local s
  s=$(curl -fsSL --retry 3 "$BASE/$1" | awk -v f="$2" '$2 == f || $2 == "*" f { print $1 }')
  [[ $s =~ ^[0-9a-f]{64}$ ]] || { echo "no SHA-256 sum for $2 in $1" >&2; exit 1; }
  echo "$s"
}
AMD64=$(sum "dispofold-$VERSION-linux-SHA256SUMS.txt" "Dispofold-$VERSION-linux-amd64.deb")
ARM64=$(sum "dispofold-$VERSION-linux-arm64-SHA256SUMS.txt" "Dispofold-$VERSION-linux-arm64.deb")
OLD=$(sed -n 's/^pkgver=//p' "$DIR/PKGBUILD")

sed -i -E -e "s/^pkgver=.*/pkgver=$VERSION/" -e 's/^pkgrel=.*/pkgrel=1/' \
  -e "s/^sha256sums_x86_64=.*/sha256sums_x86_64=('$AMD64')/" \
  -e "s/^sha256sums_aarch64=.*/sha256sums_aarch64=('$ARM64')/" "$DIR/PKGBUILD"
sed -i -E -e "s/^(\tpkgver = ).*/\1$VERSION/" -e 's/^(\tpkgrel = ).*/\11/' \
  -e "/^\tsource_(x86_64|aarch64) = /s/(v|-)${OLD//./\\.}([/-])/\1$VERSION\2/g" \
  -e "s/^(\tsha256sums_x86_64 = ).*/\1$AMD64/" \
  -e "s/^(\tsha256sums_aarch64 = ).*/\1$ARM64/" "$DIR/.SRCINFO"

if command -v makepkg >/dev/null; then
  (cd "$DIR" && makepkg --printsrcinfo) | diff - "$DIR/.SRCINFO" || { echo ".SRCINFO differs from makepkg"; exit 1; }
fi
grep -cF "$VERSION" "$DIR/.SRCINFO" | grep -qx 3 || { echo ".SRCINFO does not name $VERSION three times"; exit 1; }
echo "dispofold-bin $VERSION-1: x86_64 $AMD64, aarch64 $ARM64"
