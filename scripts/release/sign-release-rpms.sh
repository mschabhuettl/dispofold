#!/usr/bin/env bash
# Signs the rpm files of a release in a job that runs no build code (job package-repo, docs/release.md,
# "Paketquellen"): the build jobs hand over their unsigned rpm files with a list of their SHA-256 (rpm.sha256); each
# must match it and the list must name exactly these files. The signed copies go to <out-dir> with the checksum
# file of this part of the release, dispofold-<version>-rpm-SHA256SUMS.txt.
# Usage: scripts/release/sign-release-rpms.sh <out-dir> <version> <unsigned-dir>...
# Environment: as scripts/release/sign-rpm.sh (scripts/release/with-package-key.sh sets it).
set -euo pipefail
OUT=${1:?output dir}
VERSION=${2:?version}
shift 2
[ $# -gt 0 ] || { echo "no directory of unsigned rpm files" >&2; exit 1; }
HERE=$(cd "$(dirname "$0")" && pwd)
mkdir -p "$OUT"
for dir in "$@"; do
  (cd "$dir" && sha256sum --quiet -c rpm.sha256) || { echo "$dir: an rpm differs from what its build job listed" >&2; exit 1; }
  listed=$(cut -d' ' -f3- "$dir/rpm.sha256" | sort)
  present=$(cd "$dir" && for f in *.rpm; do echo "$f"; done | sort)
  [ "$listed" = "$present" ] || { echo "$dir: the list names other files than the directory holds" >&2; exit 1; }
  cp "$dir"/*.rpm "$OUT/"
done
"$HERE/sign-rpm.sh" "$OUT"/*.rpm
(cd "$OUT" && sha256sum -- *.rpm > "dispofold-$VERSION-rpm-SHA256SUMS.txt")
