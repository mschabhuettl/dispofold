#!/usr/bin/env bash
# Points the Chocolatey package packaging/chocolatey/ at a published release: the version and the links to its tag in
# dispofold.nuspec, URL and SHA-256 of the Windows setup in tools/chocolateyInstall.ps1 and tools/VERIFICATION.txt
# (the sum from the release's SHA256SUMS file). Run it after every release (docs/release.md), then commit; the workflow chocolatey.yml packs,
# installs, upgrades and uninstalls the package. Nothing goes to the Chocolatey community repository.
# Usage: tools/chocolatey/update.sh <version> [package folder]   (0.57.0 or v0.57.0; default packaging/chocolatey)
# Needs: curl.
set -euo pipefail
VERSION=${1:?version, e.g. 0.57.0}
VERSION=${VERSION#v}
[[ $VERSION =~ ^[0-9]+\.[0-9]+\.[0-9]+$ ]] || { echo "not a version: $VERSION"; exit 1; }
DIR=${2:-$(dirname "$0")/../../packaging/chocolatey}
BASE=https://github.com/mschabhuettl/dispofold/releases/download/v$VERSION
SETUP=Dispofold-$VERSION-windows-setup.exe
SHA=$(curl -fsSL --retry 3 "$BASE/dispofold-$VERSION-windows-SHA256SUMS.txt" |
  awk -v f="$SETUP" '$2 == f || $2 == "*" f { print toupper($1) }')
[[ $SHA =~ ^[0-9A-F]{64}$ ]] || { echo "no SHA-256 sum for $SETUP" >&2; exit 1; }
OLD=$(sed -n 's|^ *<version>\(.*\)</version>$|\1|p' "$DIR/dispofold.nuspec")
[[ $OLD =~ ^[0-9]+\.[0-9]+\.[0-9]+$ ]] || { echo "no version in $DIR/dispofold.nuspec" >&2; exit 1; }
sed -i -E -e "s|^( *<version>)[^<]*(</version>)$|\1$VERSION\2|" \
  -e "s#([/@])v${OLD//./\\.}([/<])#\1v$VERSION\2#g" "$DIR/dispofold.nuspec"
sed -i -E -e "s|^( *url64bit *= *')[^']*'$|\1$BASE/$SETUP'|" \
  -e "s|^( *checksum64 *= *')[^']*'$|\1$SHA'|" "$DIR/tools/chocolateyInstall.ps1"
# the links and file names of the release, and the sum
sed -i -E -e "/https:|Dispofold-/s/${OLD//./\\.}/$VERSION/g" -e "s|^( *SHA-256: ).*|\1$SHA|" "$DIR/tools/VERIFICATION.txt"
echo "Chocolatey package: $OLD -> $VERSION, setup SHA-256 $SHA"
