#!/usr/bin/env bash
# The package sources of a release (docs/release.md, "Paketquellen"): checks that every rpm carries the signature
# of the key, then writes the apt metadata (scripts/release/apt-repo.sh) and the rpm repodata
# (scripts/release/rpm-repo.sh, packages from <base-url>) and checks their signatures against the public key.
# Usage: scripts/release/package-sources.sh <package-dir> <apt-out> <rpm-out> <base-url> <version>
#   <apt-out> also gets dispofold-<version>-apt-SHA256SUMS.txt, the checksum file of this part of the release.
# Environment: GPG_HOMEDIR, GPG_KEY_ID, PUBLIC_KEY (scripts/release/with-package-key.sh sets them).
set -euo pipefail
PKGS=${1:?package dir}
APT_OUT=${2:?apt output dir}
RPM_OUT=${3:?rpm output dir}
BASE=${4:?base url}
VERSION=${5:?version}
: "${GPG_KEY_ID:?}" "${PUBLIC_KEY:?}"
HERE=$(cd "$(dirname "$0")" && pwd)
DB=$(mktemp -d)
trap 'rm -rf "${DB:?}"' EXIT
"$HERE/sign-rpm.sh" --check "$PKGS"/*.rpm
"$HERE/apt-repo.sh" "$PKGS" "$APT_OUT"
"$HERE/rpm-repo.sh" "$PKGS" "$RPM_OUT" "$BASE"
# the signed lists, checked against the public key alone (as apt and dnf do)
gpg --dearmor < "$PUBLIC_KEY" > "$DB/key.gpg"
gpgv --keyring "$DB/key.gpg" "$APT_OUT/InRelease"
gpgv --keyring "$DB/key.gpg" "$APT_OUT/Release.gpg" "$APT_OUT/Release"
gpgv --keyring "$DB/key.gpg" "$RPM_OUT/repodata/repomd.xml.asc" "$RPM_OUT/repodata/repomd.xml"
(cd "$APT_OUT" && sha256sum -- * > "dispofold-$VERSION-apt-SHA256SUMS.txt")
