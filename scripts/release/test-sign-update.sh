#!/usr/bin/env bash
# Test of scripts/release/sign-update.sh with a throwaway key (run in CI, not on a developer's machine): the
# signature equals that of "SignTool sign" with the same key, through the environment (the tag run) and a key file
# (the dry run); a public key of another key fails and leaves no signature; a missing secret fails; an openssl
# earlier in PATH and an OpenSSL configuration from the environment are not used.
# Usage: scripts/release/test-sign-update.sh   (LAUNCHER_JAR: default backend/target/dispofold-launcher.jar)
set -euo pipefail
ROOT=$(cd "$(dirname "$0")/../.." && pwd)
JAR=${LAUNCHER_JAR:-$ROOT/backend/target/dispofold-launcher.jar}
[ -f "$JAR" ] || { echo "launcher jar missing: $JAR" >&2; exit 1; }
WORK=$(mktemp -d)
trap 'rm -rf "${WORK:?}"' EXIT
fail=0
check() { # check <case> <condition...>
  local name=$1; shift
  if "$@"; then echo "ok: $name"; else echo "FAIL: $name"; cat "$WORK/out" 2>/dev/null; fail=1; fi
}
keypair() { # keypair <dir>: key (Base64 PKCS#8 DER) and public (Base64 X.509 DER)
  mkdir -p "$1"
  openssl genpkey -algorithm ed25519 -outform DER -out "$1/key.der"
  openssl pkey -inform DER -in "$1/key.der" -pubout -outform DER -out "$1/public.der"
  base64 -w0 < "$1/key.der" > "$1/key"
  base64 -w0 < "$1/public.der" > "$1/public"
}
keypair "$WORK/a"
keypair "$WORK/b"
mkdir "$WORK/java" "$WORK/env" "$WORK/file" "$WORK/other" "$WORK/missing" "$WORK/hooks"
printf '{"version": "1.2.3", "files": {"quarkus-run.jar": "%s"}}' "$(printf run | sha256sum | cut -d' ' -f1)" \
  > "$WORK/bundle.json"
for d in java env file other missing hooks; do cp "$WORK/bundle.json" "$WORK/$d/"; done
java -cp "$JAR" app.dispofold.desktop.update.SignTool sign "$WORK/a/key" "$WORK/java/bundle.json"

if UPDATE_SIGNING_KEY=$(cat "$WORK/a/key") "$ROOT/scripts/release/sign-update.sh" "$WORK/env/bundle.json" \
    "$(cat "$WORK/a/public")" > "$WORK/out" 2>&1; then rc=0; else rc=$?; fi
check "key from the environment: the signature of SignTool sign" \
  test "$rc" = 0 -a -s "$WORK/java/bundle.json.sig"
check "  ... byte for byte" cmp -s "$WORK/env/bundle.json.sig" "$WORK/java/bundle.json.sig"

if "$ROOT/scripts/release/sign-update.sh" "$WORK/file/bundle.json" "$(cat "$WORK/a/public")" "$WORK/a/key" \
    > "$WORK/out" 2>&1; then rc=0; else rc=$?; fi
check "key from a file: the same signature" \
  test "$rc" = 0 -a -n "$(cmp "$WORK/file/bundle.json.sig" "$WORK/java/bundle.json.sig" && echo same)"

if UPDATE_SIGNING_KEY=$(cat "$WORK/a/key") "$ROOT/scripts/release/sign-update.sh" "$WORK/other/bundle.json" \
    "$(cat "$WORK/b/public")" > "$WORK/out" 2>&1; then rc=0; else rc=$?; fi
check "public key of another key: fails, no signature" test "$rc" != 0 -a ! -e "$WORK/other/bundle.json.sig"
check "  ... and says why" grep -q "does not verify against the public key" "$WORK/out"

if env -u UPDATE_SIGNING_KEY "$ROOT/scripts/release/sign-update.sh" "$WORK/missing/bundle.json" \
    "$(cat "$WORK/a/public")" > "$WORK/out" 2>&1; then rc=0; else rc=$?; fi
check "secret missing: fails" test "$rc" != 0 -a ! -e "$WORK/missing/bundle.json.sig"

mkdir "$WORK/bin"
printf '#!/bin/sh\necho used > "%s/fake-openssl"\nexit 1\n' "$WORK" > "$WORK/bin/openssl"
chmod +x "$WORK/bin/openssl"
printf 'this is no OpenSSL configuration [\n' > "$WORK/broken.cnf"
if PATH="$WORK/bin:$PATH" OPENSSL_CONF="$WORK/broken.cnf" UPDATE_SIGNING_KEY=$(cat "$WORK/a/key") \
    "$ROOT/scripts/release/sign-update.sh" "$WORK/hooks/bundle.json" "$(cat "$WORK/a/public")" \
    > "$WORK/out" 2>&1; then rc=0; else rc=$?; fi
check "an openssl earlier in PATH and OPENSSL_CONF: not used" \
  test "$rc" = 0 -a ! -e "$WORK/fake-openssl" -a -s "$WORK/hooks/bundle.json.sig"

[ "$fail" = 0 ] || { echo "test-sign-update: FAILED"; exit 1; }
echo "test-sign-update: OK"
