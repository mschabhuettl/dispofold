#!/usr/bin/env bash
# Copies the live rpm source (repomd.xml, its signature and the files it lists, each checked) from the site, so
# that the Pages deploy of a patch of an older minor keeps the source of the newest version (docs/release.md,
# "Paketquellen").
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
# each file as repomd.xml (just verified) lists it
python3 -I - "$OUT" <<'PY'
import hashlib, os, sys, xml.etree.ElementTree as ET
out = sys.argv[1]
ns = {"r": "http://linux.duke.edu/metadata/repo"}
for d in ET.parse(os.path.join(out, "repodata/repomd.xml")).getroot().findall("r:data", ns):
    path = os.path.join(out, d.find("r:location", ns).get("href"))
    want = d.find("r:checksum", ns)
    if want.get("type") != "sha256" or hashlib.sha256(open(path, "rb").read()).hexdigest() != want.text:
        sys.exit(f"{path}: checksum does not match repomd.xml")
PY
echo "rpm source kept from $URL: $(wc -w <<<"$files") files"
