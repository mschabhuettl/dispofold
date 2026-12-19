#!/usr/bin/env bash
# Test of scripts/release/sign-rpm.sh with two throwaway keys (run in CI, not on a developer's machine), on a copy of
# a published rpm: signed with the key it passes, signing and checking; unsigned, signed with another key, the rpm as
# published (signed with a key not given) and a damaged signed one are refused, each with rpm's output and the reason.
# Usage: scripts/release/test-sign-rpm.sh <file.rpm>
set -euo pipefail
HERE=$(cd "$(dirname "$0")" && pwd)
RPM=$(cd "$(dirname "${1:?rpm}")" && pwd)/$(basename "$1")
WORK=$(mktemp -d)
export GNUPGHOME=$WORK/gnupg
trap 'gpgconf --kill all 2> /dev/null || true; rm -rf "${WORK:?}"' EXIT
mkdir -m 700 "$GNUPGHOME"
key() { # key <name>: generates a throwaway key, writes <name>.asc, prints its fingerprint
  gpg --batch --quiet --passphrase '' --quick-gen-key "Throwaway $1 <$1@dispofold.invalid>" rsa3072 sign never
  gpg --armor --export "$1@dispofold.invalid" > "$WORK/$1.asc"
  gpg --list-keys --with-colons "$1@dispofold.invalid" | awk -F: '/^fpr/ && !f {f = $10} END {print f}'
}
# the version on the runner: rpm's output and exit codes differ between versions
rpm --version
A=$(key a)
B=$(key b)
fail=0
sign() { # sign <key id> <public key> <file>: sign-rpm.sh with that key; its output in $WORK/out
  GPG_HOMEDIR=$GNUPGHOME GPG_KEY_ID=$1 PUBLIC_KEY=$2 "$HERE/sign-rpm.sh" "$3" > "$WORK/out" 2>&1
}
verify() { # verify <file>: sign-rpm.sh --check against the key a; its output in $WORK/out
  PUBLIC_KEY=$WORK/a.asc "$HERE/sign-rpm.sh" --check "$1" > "$WORK/out" 2>&1
}
passes() { # passes <case> <command...>
  local name=$1; shift
  if "$@"; then echo "ok: $name"; else cat "$WORK/out"; echo "FAIL: $name refused"; fail=1; fi
}
refused() { # refused <case> <reason in the output (grep -E)> <rpm's line in the output (grep -E)> <command...>
  local name=$1 reason=$2 line=$3; shift 3
  if "$@"; then cat "$WORK/out"; echo "FAIL: $name accepted"; fail=1
  elif ! grep -Eq "$reason" "$WORK/out" || ! grep -Eq "$line" "$WORK/out"; then
    cat "$WORK/out"; echo "FAIL: $name refused without the reason and rpm's output"; fail=1
  else echo "ok: $name refused ($(tail -n 1 "$WORK/out"))"; fi
}

cp "$RPM" "$WORK/signed.rpm"
passes "signed with the key" sign "$A" "$WORK/a.asc" "$WORK/signed.rpm"
passes "  ... and checked without the secret" verify "$WORK/signed.rpm"

cp "$WORK/signed.rpm" "$WORK/unsigned.rpm"
rpmsign --delsign "$WORK/unsigned.rpm" > /dev/null
refused "unsigned" 'not signed with the key' 'digest: OK' verify "$WORK/unsigned.rpm"

cp "$RPM" "$WORK/other.rpm"
passes "signed with the other key (with its own public key)" sign "$B" "$WORK/b.asc" "$WORK/other.rpm"
refused "signed with the other key" 'not signed with the key' '[Ss]ignature.*NOKEY' verify "$WORK/other.rpm"
refused "  ... also when signing with the key a over a public key of b" 'not signed with the key' '[Ss]ignature.*NOKEY' \
  sign "$A" "$WORK/b.asc" "$WORK/signed.rpm"

cp "$RPM" "$WORK/published.rpm"
refused "the rpm as published (its key not given)" 'not signed with the key' 'NOKEY|digest: OK' \
  verify "$WORK/published.rpm"

# one byte near the end changed: in the payload, which the signed header holds the digest of
cp "$WORK/signed.rpm" "$WORK/damaged.rpm"
python3 -I -c 'import sys
with open(sys.argv[1], "r+b") as f:
    f.seek(-64, 2); b = f.read(1); f.seek(-64, 2); f.write(bytes([b[0] ^ 0xFF]))' "$WORK/damaged.rpm"
refused "damaged after signing" 'damaged' 'BAD' verify "$WORK/damaged.rpm"

[ "$fail" = 0 ] || { echo "sign-rpm.sh: refusals or signing failed"; exit 1; }
echo "sign-rpm.sh: signs and checks with the key, refuses unsigned, another key, the published and a damaged rpm"
