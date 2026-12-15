#!/usr/bin/env bash
# Writes the repodata of an rpm repository for the .rpm files of a release, with a signed repomd.xml. The packages
# stay where they are: every location carries <base-url> (xml:base), for the release the download address of its
# files, so that only the repodata goes onto GitHub Pages (docs/release.md, "Paketquellen").
# Usage: scripts/release/rpm-repo.sh <rpm-dir> <out-dir> <base-url>
# Environment: GPG_HOMEDIR and GPG_KEY_ID (the signing key). Needs: createrepo_c, gpg.
set -euo pipefail
RPMS=$(cd "${1:?rpm directory}" && pwd)
OUT=${2:?output directory}
BASE=${3:?base url}
: "${GPG_HOMEDIR:?}" "${GPG_KEY_ID:?}"
ls "$RPMS"/*.rpm > /dev/null
mkdir -p "$OUT"
OUT=$(cd "$OUT" && pwd)
rm -rf "${OUT:?}/repodata"
# gzip: read by every dnf and yum, and by the checks of the release
createrepo_c --quiet --general-compress-type gz --baseurl "${BASE%/}/" --outputdir "$OUT" "$RPMS"
gpg --homedir "$GPG_HOMEDIR" --batch --yes --quiet --local-user "$GPG_KEY_ID" --digest-algo SHA512 \
  --armor --detach-sign -o "$OUT/repodata/repomd.xml.asc" "$OUT/repodata/repomd.xml"
echo "rpm repository in $OUT, packages from $BASE"
