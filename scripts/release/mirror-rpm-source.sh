#!/usr/bin/env bash
# Copies the live rpm source (repomd.xml, its signature and the files it lists) from the site, so that the Pages
# deploy of a patch of an older minor keeps the source of the newest version (docs/release.md, "Paketquellen").
# Usage: scripts/release/mirror-rpm-source.sh <rpm-source-url> <out-dir> <public-key>
set -euo pipefail
URL=${1:?url of the rpm source}
OUT=${2:?output dir}
KEY=${3:?armored public key}
mkdir -p "$OUT/repodata"
get() { curl -fsSL --retry 3 -o "$OUT/$1" "$URL/$1"; }
get repodata/repomd.xml
get repodata/repomd.xml.asc
KEYRING=$(mktemp)
trap 'rm -f "${KEYRING:?}"' EXIT
gpg --dearmor < "$KEY" > "$KEYRING"
gpgv --keyring "$KEYRING" "$OUT/repodata/repomd.xml.asc" "$OUT/repodata/repomd.xml"
files=$(grep -o '<location href="repodata/[^"]*"' "$OUT/repodata/repomd.xml" | cut -d'"' -f2)
[ -n "$files" ] || { echo "no files listed in $URL/repodata/repomd.xml" >&2; exit 1; }
for f in $files; do get "$f"; done
echo "rpm source kept from $URL: $(wc -w <<<"$files") files"
