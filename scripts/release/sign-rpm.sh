#!/usr/bin/env bash
# Signs .rpm files with the key of the package sources and checks each signature against the public key, as dnf
# does with gpgcheck=1. The release signs before it writes the checksums (docs/release.md).
# Usage: scripts/release/sign-rpm.sh <file.rpm>...
# Environment: GPG_HOMEDIR and GPG_KEY_ID (the signing key), PUBLIC_KEY (its public part, armored). Needs: rpmsign.
set -euo pipefail
: "${GPG_HOMEDIR:?}" "${GPG_KEY_ID:?}" "${PUBLIC_KEY:?}"
[ $# -gt 0 ] || { echo "no rpm given" >&2; exit 1; }
DB=$(mktemp -d)
trap 'rm -rf "${DB:?}"' EXIT
rpmkeys --dbpath "$DB" --import "$PUBLIC_KEY"
for f in "$@"; do
  rpmsign --define "_gpg_name $GPG_KEY_ID" --define "_gpg_path $GPG_HOMEDIR" --define "_gpg_digest_algo sha256" \
    --addsign "$f" > /dev/null
  out=$(rpmkeys --dbpath "$DB" --checksig -v "$f")
  # the header signature of the key must be there and OK, not only the digests
  grep -qiE "signature, key id [0-9a-f]*${GPG_KEY_ID: -8}: OK" <<<"$out" || { echo "$out" >&2; echo "no valid signature: $f" >&2; exit 1; }
  echo "signed: $(basename "$f")"
done
