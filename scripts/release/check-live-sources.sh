#!/usr/bin/env bash
# Checks the published package sources as apt and dnf see them (docs/release.md, "Paketquellen"): InRelease of the
# apt source (.../releases/latest/download/) and repomd.xml of the rpm source (Pages) are there and signed by the
# public key of the repository. A release that makes itself "latest" without the apt lists, or a Pages deployment
# without packages/ (a tag from a branch without the package sources), fails here.
# Usage: scripts/release/check-live-sources.sh [<apt-url> <rpm-url>]
#   default: the URIs of packaging/repo/dispofold.sources and the baseurl of packaging/repo/dispofold.repo
set -euo pipefail
ROOT=$(cd "$(dirname "$0")/../.." && pwd)
APT_URL=${1:-$(sed -n 's/^URIs: //p' "$ROOT/packaging/repo/dispofold.sources")}
RPM_URL=${2:-$(sed -n 's/^baseurl=//p' "$ROOT/packaging/repo/dispofold.repo")}
WORK=$(mktemp -d)
trap 'rm -rf "${WORK:?}"' EXIT
gpg --dearmor < "$ROOT/packaging/repo/dispofold-packages.asc" > "$WORK/key.gpg"
get() { curl -fsSL --retry 3 --retry-delay 20 -o "$WORK/$2" "$1" || { echo "not reachable: $1" >&2; exit 1; }; }
get "${APT_URL%/}/InRelease" InRelease
gpgv --keyring "$WORK/key.gpg" "$WORK/InRelease" 2> /dev/null || { echo "InRelease of $APT_URL: no valid signature" >&2; exit 1; }
get "${RPM_URL%/}/repodata/repomd.xml" repomd.xml
get "${RPM_URL%/}/repodata/repomd.xml.asc" repomd.xml.asc
gpgv --keyring "$WORK/key.gpg" "$WORK/repomd.xml.asc" "$WORK/repomd.xml" 2> /dev/null ||
  { echo "repomd.xml of $RPM_URL: no valid signature" >&2; exit 1; }
echo "ok: apt source $APT_URL and rpm source $RPM_URL are there and signed"
