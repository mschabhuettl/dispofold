#!/usr/bin/env bash
# Signs .rpm files with the key of the package sources and checks each signature against the public key, as dnf
# does with gpgcheck=1. The release signs before it writes the checksums (docs/release.md).
# Usage: scripts/release/sign-rpm.sh [--check] <file.rpm>...   (--check: only checks the signatures)
# Environment: GPG_HOMEDIR and GPG_KEY_ID (the signing key), PUBLIC_KEY (its public part, armored). Needs: rpmsign.
set -euo pipefail
: "${GPG_HOMEDIR:?}" "${GPG_KEY_ID:?}" "${PUBLIC_KEY:?}"
CHECK=
[ "${1:-}" = --check ] && { CHECK=1; shift; }
[ $# -gt 0 ] || { echo "no rpm given" >&2; exit 1; }
DB=$(mktemp -d)
trap 'rm -rf "${DB:?}"' EXIT
rpmkeys --dbpath "$DB" --import "$PUBLIC_KEY"
# key_ok <checksig output>: an OK header signature by GPG_KEY_ID or one of its subkeys (rpm prints "key ID <id>" or,
# newer, "key fingerprint: <fingerprint>", of whichever key signed)
key_ok() {
  local fprs id fpr
  fprs=$(gpg --show-keys --with-colons "$PUBLIC_KEY" | awk -F: -v k="$GPG_KEY_ID" \
    '$1 == "pub" {n++} $1 == "fpr" && $10 == k {mine = n} $1 == "fpr" {f[n] = f[n] " " $10} END {print f[mine]}')
  while read -r id; do
    for fpr in $fprs; do [[ -n "$id" && "$fpr" == *"${id^^}" ]] && return 0; done
  done < <(sed -nE 's/.*signature, key (id|fingerprint:) ([0-9a-f]+): OK.*/\2/Ip' <<<"$1")
  return 1
}
for f in "$@"; do
  [ -n "$CHECK" ] || rpmsign --define "_gpg_name $GPG_KEY_ID" --define "_gpg_path $GPG_HOMEDIR" --define "_gpg_digest_algo sha256" \
    --define "__gpg $(command -v gpg)" --addsign "$f" > /dev/null
  out=$(rpmkeys --dbpath "$DB" --checksig -v "$f")
  # the header signature of the key must be there and OK, not only the digests
  key_ok "$out" || { echo "$out" >&2; echo "not signed with the key of the package sources: $f" >&2; exit 1; }
  echo "signed: $(basename "$f")"
done
