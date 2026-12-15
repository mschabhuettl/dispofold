#!/usr/bin/env bash
# The package sources of a release (docs/release.md, "Paketquellen"), in the steps of the job package-repo that run
# without the key; the signing steps in between are scripts/release/sign-rpm.sh and sign-sources.sh through
# scripts/release/with-package-key.sh.
#   build <package-dir> <apt-out> <rpm-out> <base-url>
#       checks that every rpm carries a signature of a key of the public key file, then writes the apt metadata
#       (scripts/release/apt-repo.sh) and the rpm repodata (scripts/release/rpm-repo.sh, packages from <base-url>),
#       both unsigned
#   verify <apt-out> <rpm-out> <version>
#       checks the signed lists against the public key file alone (as apt and dnf do) and writes
#       dispofold-<version>-apt-SHA256SUMS.txt, the checksum file of the apt part of the release
# Environment: PUBLIC_KEY (default packaging/repo/dispofold-packages.asc).
set -euo pipefail
HERE=$(cd "$(dirname "$0")" && pwd)
export PUBLIC_KEY=${PUBLIC_KEY:-$HERE/../../packaging/repo/dispofold-packages.asc}
case "${1:-}" in
  build)
    PKGS=${2:?package dir}
    APT_OUT=${3:?apt output dir}
    RPM_OUT=${4:?rpm output dir}
    BASE=${5:?base url}
    # no key here: the lists stay unsigned
    unset GPG_HOMEDIR GPG_KEY_ID GPG_KEY_IDS
    "$HERE/sign-rpm.sh" --check "$PKGS"/*.rpm
    "$HERE/apt-repo.sh" "$PKGS" "$APT_OUT"
    "$HERE/rpm-repo.sh" "$PKGS" "$RPM_OUT" "$BASE"
    ;;
  verify)
    APT_OUT=${2:?apt output dir}
    RPM_OUT=${3:?rpm output dir}
    VERSION=${4:?version}
    DB=$(mktemp -d)
    trap 'rm -rf "${DB:?}"' EXIT
    gpg --dearmor < "$PUBLIC_KEY" > "$DB/key.gpg"
    gpgv --keyring "$DB/key.gpg" "$APT_OUT/InRelease"
    gpgv --keyring "$DB/key.gpg" "$APT_OUT/Release.gpg" "$APT_OUT/Release"
    gpgv --keyring "$DB/key.gpg" "$RPM_OUT/repodata/repomd.xml.asc" "$RPM_OUT/repodata/repomd.xml"
    (cd "$APT_OUT" && sha256sum -- * > "dispofold-$VERSION-apt-SHA256SUMS.txt")
    ;;
  *) echo "usage: $0 build <package-dir> <apt-out> <rpm-out> <base-url> | verify <apt-out> <rpm-out> <version>" >&2; exit 2 ;;
esac
