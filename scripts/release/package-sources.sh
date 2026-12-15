#!/usr/bin/env bash
# The package sources of a release (docs/release.md, "Paketquellen"): checks that every rpm carries the signature
# of the key, then writes the apt metadata (scripts/release/apt-repo.sh) and the rpm repodata
# (scripts/release/rpm-repo.sh, packages from <base-url>).
# Usage: scripts/release/package-sources.sh <package-dir> <apt-out> <rpm-out> <base-url>
# Environment: GPG_HOMEDIR, GPG_KEY_ID, PUBLIC_KEY (scripts/release/with-package-key.sh sets them).
set -euo pipefail
PKGS=${1:?package dir}
APT_OUT=${2:?apt output dir}
RPM_OUT=${3:?rpm output dir}
BASE=${4:?base url}
: "${GPG_KEY_ID:?}" "${PUBLIC_KEY:?}"
HERE=$(cd "$(dirname "$0")" && pwd)
DB=$(mktemp -d)
trap 'rm -rf "${DB:?}"' EXIT
rpmkeys --dbpath "$DB" --import "$PUBLIC_KEY"
for f in "$PKGS"/*.rpm; do
  out=$(rpmkeys --dbpath "$DB" --checksig -v "$f")
  grep -qiE "signature, key id ${GPG_KEY_ID: -8}: OK" <<<"$out" \
    || { echo "$out" >&2; echo "not signed with the key of the package sources: $f" >&2; exit 1; }
done
"$HERE/apt-repo.sh" "$PKGS" "$APT_OUT"
"$HERE/rpm-repo.sh" "$PKGS" "$RPM_OUT" "$BASE"
