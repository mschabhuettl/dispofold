#!/usr/bin/env bash
# Writes the metadata of a flat apt repository for the .deb files of a release: Packages, Packages.gz, Release and
# its signatures InRelease and Release.gpg. The release attaches them next to the .deb files, so that
#   deb [signed-by=...] https://github.com/<owner>/<repo>/releases/latest/download ./
# is a source with the newest version (docs/release.md, "Paketquellen"). File names in Packages are relative.
# Usage: scripts/release/apt-repo.sh <deb-dir> <out-dir>
# Environment: GPG_HOMEDIR and GPG_KEY_ID (the signing key); GPG_KEY_IDS (optional, space separated) signs with
# each of these keys instead, during a change of key (scripts/release/with-package-key.sh). Needs: apt-ftparchive
# (apt-utils), gpg.
set -euo pipefail
DEBS=$(cd "${1:?deb directory}" && pwd)
OUT=${2:?output directory}
: "${GPG_HOMEDIR:?}" "${GPG_KEY_ID:?}"
mkdir -p "$OUT"
OUT=$(cd "$OUT" && pwd)
archs=$(for f in "$DEBS"/*.deb; do dpkg-deb -f "$f" Architecture; done | sort -u | tr '\n' ' ')
[ -n "$archs" ] || { echo "no .deb in $DEBS" >&2; exit 1; }
(cd "$DEBS" && apt-ftparchive packages .) > "$OUT/Packages"
gzip -9n < "$OUT/Packages" > "$OUT/Packages.gz"
apt-ftparchive -o APT::FTPArchive::Release::Origin=Dispofold -o APT::FTPArchive::Release::Label=Dispofold \
  -o "APT::FTPArchive::Release::Architectures=${archs% }" release "$OUT" > "$OUT/Release.tmp"
mv "$OUT/Release.tmp" "$OUT/Release"
sign=(gpg --homedir "$GPG_HOMEDIR" --batch --yes --quiet --digest-algo SHA512)
for key in ${GPG_KEY_IDS:-$GPG_KEY_ID}; do sign+=(--local-user "$key"); done
"${sign[@]}" --clearsign -o "$OUT/InRelease" "$OUT/Release"
"${sign[@]}" --armor --detach-sign -o "$OUT/Release.gpg" "$OUT/Release"
echo "apt repository for $archs in $OUT"
