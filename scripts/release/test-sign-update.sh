#!/usr/bin/env bash
# Test of scripts/release/sign-update.sh with a throwaway key (run in CI, not on a developer's machine): the
# signature equals that of "SignTool sign" with the same key, through the environment (the tag run) and a key file
# (the dry run) and from a secret with CRLF and quotes in it; a public key of another key fails and leaves no signature; a missing secret fails; an openssl
# earlier in PATH and an OpenSSL configuration from the environment are not used. Then the whole chain of the
# release (SignTool manifest, sign-update.sh, SignTool assemble) and scripts/release/check-update-zip.py on its zip:
# it passes, and fails with the public key of another key and with each zip of scripts/release/test-update-zip.py.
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

mkdir "$WORK/stray"
cp "$WORK/bundle.json" "$WORK/stray/"
stray=$(printf '"%s\r\n%s"\r\n' "$(head -c 20 "$WORK/a/key")" "$(tail -c +21 "$WORK/a/key")")
if UPDATE_SIGNING_KEY=$stray "$ROOT/scripts/release/sign-update.sh" "$WORK/stray/bundle.json" \
    "$(cat "$WORK/a/public")" > "$WORK/out" 2>&1; then rc=0; else rc=$?; fi
check "a secret with CRLF and quotes: the same signature, as the program reads it" \
  test "$rc" = 0 -a -n "$(cmp "$WORK/stray/bundle.json.sig" "$WORK/java/bundle.json.sig" && echo same)"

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

mkdir -p "$WORK/chain/quarkus-app/lib"
printf run > "$WORK/chain/quarkus-app/quarkus-run.jar"
printf lib > "$WORK/chain/quarkus-app/lib/a.jar"
java -cp "$JAR" app.dispofold.desktop.update.SignTool manifest "$WORK/chain/quarkus-app" 1.2.3 "$WORK/chain/bundle.json"
UPDATE_SIGNING_KEY=$(cat "$WORK/a/key") "$ROOT/scripts/release/sign-update.sh" "$WORK/chain/bundle.json" \
  "$(cat "$WORK/a/public")" > /dev/null
java -cp "$JAR" app.dispofold.desktop.update.SignTool assemble "$WORK/chain/bundle.json" \
  "$WORK/chain/bundle.json.sig" "$WORK/chain/quarkus-app" "$WORK/chain/out" > /dev/null
zip=$WORK/chain/out/dispofold-1.2.3-update.zip
zipcheck() { # zipcheck <zip> <public key file>
  "$ROOT/scripts/release/check-update-zip.py" "$1" "$WORK/chain/bundle.json" "$WORK/chain/bundle.json.sig" \
    "$(cat "$2")" > "$WORK/out" 2>&1
}
if zipcheck "$zip" "$WORK/a/public"; then rc=0; else rc=$?; fi
check "the zip of the chain passes check-update-zip.py" test "$rc" = 0
if zipcheck "$zip" "$WORK/b/public"; then rc=0; else rc=$?; fi
check "  ... not with the public key of another key" test "$rc" != 0
python3 -I "$ROOT/scripts/release/test-update-zip.py" "$zip" "$WORK/chain/bundle.json" "$WORK/chain/bundle.json.sig" \
  "$(cat "$WORK/a/public")" > "$WORK/out" 2>&1 || fail=1
cat "$WORK/out"

[ "$fail" = 0 ] || { echo "test-sign-update: FAILED"; exit 1; }
echo "test-sign-update: OK"
