#!/usr/bin/env bash
# Writes the metadata of a flat apt repository for the .deb files of a release: Packages, Packages.gz, Release and
# its signatures InRelease and Release.gpg. The release attaches them next to the .deb files, so that
#   deb [signed-by=...] https://github.com/<owner>/<repo>/releases/latest/download ./
# is a source with the newest version (docs/release.md, "Paketquellen"). File names in Packages are relative.
# Usage: scripts/release/apt-repo.sh <deb-dir> <out-dir>
# Environment: with GPG_HOMEDIR and GPG_KEY_ID (GPG_KEY_IDS optional) it also signs the lists
# (scripts/release/sign-sources.sh); without, the release signs them in a step of its own. Needs: apt-ftparchive
# (apt-utils), gpg.
set -euo pipefail
DEBS=$(cd "${1:?deb directory}" && pwd)
OUT=${2:?output directory}
HERE=$(cd "$(dirname "$0")" && pwd)
mkdir -p "$OUT"
OUT=$(cd "$OUT" && pwd)
archs=$(for f in "$DEBS"/*.deb; do dpkg-deb -f "$f" Architecture; done | sort -u | tr '\n' ' ')
[ -n "$archs" ] || { echo "no .deb in $DEBS" >&2; exit 1; }
(cd "$DEBS" && apt-ftparchive packages .) > "$OUT/Packages"
gzip -9n < "$OUT/Packages" > "$OUT/Packages.gz"
apt-ftparchive -o APT::FTPArchive::Release::Origin=Dispofold -o APT::FTPArchive::Release::Label=Dispofold \
  -o "APT::FTPArchive::Release::Architectures=${archs% }" release "$OUT" > "$OUT/Release.tmp"
mv "$OUT/Release.tmp" "$OUT/Release"
if [ -n "${GPG_KEY_ID:-}" ]; then "$HERE/sign-sources.sh" "$OUT" -; fi
echo "apt repository for $archs in $OUT"
