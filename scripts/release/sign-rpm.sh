#!/usr/bin/env bash
# Signs .rpm files with the key of the package sources and checks each signature against the public key, as dnf
# does with gpgcheck=1. The release signs before it writes the checksums (docs/release.md).
# Usage: scripts/release/sign-rpm.sh [--check] <file.rpm>...
#   --check: only checks the signatures, without the secret: a signature by any key of PUBLIC_KEY
# Environment: PUBLIC_KEY (the public keys, armored); to sign also GPG_HOMEDIR and GPG_KEY_ID (the signing key, which
# the check then requires). Needs: rpmsign.
set -euo pipefail
: "${PUBLIC_KEY:?}"
CHECK=
[ "${1:-}" = --check ] && { CHECK=1; shift; }
[ -n "$CHECK" ] || : "${GPG_HOMEDIR:?}" "${GPG_KEY_ID:?}"
[ $# -gt 0 ] || { echo "no rpm given" >&2; exit 1; }
DB=$(mktemp -d)
trap 'rm -rf "${DB:?}"' EXIT
rpmkeys --dbpath "$DB" --import "$PUBLIC_KEY"
# key_ok <checksig output>: an OK header signature by GPG_KEY_ID or one of its subkeys, without GPG_KEY_ID by any
# key of PUBLIC_KEY (rpm prints "key ID <id>" or, newer, "key fingerprint: <fingerprint>", of whichever key signed)
key_ok() {
  local fprs id fpr
  fprs=$(gpg --show-keys --with-colons "$PUBLIC_KEY" | awk -F: -v k="${GPG_KEY_ID:-}" \
    '$1 == "pub" {n++} $1 == "fpr" && $10 == k {mine = n} $1 == "fpr" {f[n] = f[n] " " $10; all = all " " $10}
     END {print (k == "" ? all : f[mine])}')
  while read -r id; do
    for fpr in $fprs; do [[ -n "$id" && "$fpr" == *"${id^^}" ]] && return 0; done
  done < <(sed -nE 's/.*signature, key (id|fingerprint:) ([0-9a-f]+): OK.*/\2/Ip' <<<"$1")
  return 1
}
for f in "$@"; do
  [ -n "$CHECK" ] || rpmsign --define "_gpg_name $GPG_KEY_ID" --define "_gpg_path $GPG_HOMEDIR" --define "_gpg_digest_algo sha256" \
    --define "__gpg $(command -v gpg)" --addsign "$f" > /dev/null
  # rpm exits with 1 for a signature by a key not given (NOKEY) as for a damaged file: its output is the reason
  rc=0
  out=$(rpmkeys --dbpath "$DB" --checksig -v "$f" 2>&1) || rc=$?
  # the header signature of the key must be there and OK, not only the digests
  key_ok "$out" || { echo "$out" >&2; echo "not signed with the key of the package sources: $f" >&2; exit 1; }
  # and nothing else wrong, such as a payload that does not match the signed header
  [ "$rc" = 0 ] || { echo "$out" >&2; echo "damaged, rpm's check failed with exit code $rc: $f" >&2; exit 1; }
  echo "signed: $(basename "$f")"
done
