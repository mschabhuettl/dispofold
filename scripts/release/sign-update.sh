#!/usr/bin/env bash
# Signs the bundle.json of the update bundle with the release's Ed25519 key, in a job that runs no build code
# (release.yml, update-sign; docs/release.md): writes bundle.json.sig next to it, Base64 without a line break, as
# "SignTool sign" does, and checks it against the public key the program carries. SignTool assemble then builds the
# bundle from both in a job without the key.
# The key comes from the environment (UPDATE_SIGNING_KEY, Base64 of PKCS#8 DER) or from a key file in that format
# (the dry run's throwaway key). It goes into a file of mode 600 only for openssl and is removed afterwards.
# Usage: UPDATE_SIGNING_KEY=... scripts/release/sign-update.sh <bundle.json> <public key, Base64 X.509> [keyfile]
set -euo pipefail
# a fixed PATH and no environment hooks: nothing an earlier step set (GITHUB_PATH, BASH_ENV, LD_PRELOAD, an OpenSSL
# configuration or module) runs with the key
export PATH=/usr/sbin:/usr/bin:/sbin:/bin
unset BASH_ENV ENV CDPATH LD_PRELOAD LD_LIBRARY_PATH LD_AUDIT OPENSSL_CONF OPENSSL_MODULES OPENSSL_ENGINES
json=${1:?bundle.json}
public=${2:?public key (Base64 X.509)}
keyfile=${3:-}
if [ -n "$keyfile" ]; then
  key=$(< "$keyfile")
else
  key=${UPDATE_SIGNING_KEY:?the secret UPDATE_SIGNING_KEY is missing}
fi
unset UPDATE_SIGNING_KEY
WORK=$(mktemp -d)
trap 'rm -rf "${WORK:?}"' EXIT
# every character outside the Base64 alphabet dropped, as the program's own (MIME) decoder does (a secret pasted
# with CRLF, spaces or quotes)
(umask 077 && printf '%s' "$key" | tr -cd 'A-Za-z0-9+/=' | base64 -d > "$WORK/key.der") \
  || { echo "the update key is not Base64" >&2; exit 1; }
unset key
printf '%s' "$public" | base64 -d > "$WORK/public.der" || { echo "the public key is not Base64" >&2; exit 1; }
openssl pkeyutl -sign -rawin -keyform DER -inkey "$WORK/key.der" -in "$json" -out "$WORK/sig"
rm -f "$WORK/key.der"
[ "$(wc -c < "$WORK/sig")" -eq 64 ] || { echo "openssl gave no Ed25519 signature" >&2; exit 1; }
if ! openssl pkeyutl -verify -rawin -pubin -keyform DER -inkey "$WORK/public.der" -in "$json" -sigfile "$WORK/sig" \
    > /dev/null; then
  echo "the signature does not verify against the public key of the program: another key?" >&2; exit 1
fi
base64 -w0 < "$WORK/sig" > "$(dirname "$json")/bundle.json.sig"
echo "bundle.json signed ($(sha256sum "$json" | cut -d' ' -f1)), verified against the program's public key"
