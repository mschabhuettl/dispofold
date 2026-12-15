#!/usr/bin/env bash
# Writes the repodata of an rpm repository for the .rpm files of a release, with a signed repomd.xml. The packages
# stay where they are: every location carries <base-url> (xml:base), for the release the download address of its
# files, so that only the repodata goes onto GitHub Pages (docs/release.md, "Paketquellen").
# Usage: scripts/release/rpm-repo.sh <rpm-dir> <out-dir> <base-url>
# Environment: with GPG_HOMEDIR and GPG_KEY_ID it also signs repomd.xml (scripts/release/sign-sources.sh); without,
# the release signs it in a step of its own. Needs: createrepo_c, gpg.
set -euo pipefail
RPMS=$(cd "${1:?rpm directory}" && pwd)
OUT=${2:?output directory}
BASE=${3:?base url}
HERE=$(cd "$(dirname "$0")" && pwd)
ls "$RPMS"/*.rpm > /dev/null
mkdir -p "$OUT"
OUT=$(cd "$OUT" && pwd)
rm -rf "${OUT:?}/repodata"
# gzip: read by every dnf and yum, and by the checks of the release
createrepo_c --quiet --general-compress-type gz --baseurl "${BASE%/}/" --outputdir "$OUT" "$RPMS"
if [ -n "${GPG_KEY_ID:-}" ]; then "$HERE/sign-sources.sh" - "$OUT"; fi
echo "rpm repository in $OUT, packages from $BASE"
