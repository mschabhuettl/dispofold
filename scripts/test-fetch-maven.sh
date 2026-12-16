#!/usr/bin/env bash
# Test of scripts/fetch-maven.sh without network: a small Maven archive built here, curl and sleep replaced, the real
# backend/mvnw with test properties (the archive's sum). Cases: empty cache; checked archive in the cache (no
# download); tampered archive in the cache (discarded, fetched again); downloads with another sum (fails, no folder);
# failed downloads (the status of the address in the message);
# a planted folder of the wrapper (replaced, never run); properties without the sum (fails).
set -euo pipefail
unset MAVEN_USER_HOME MVNW_REPOURL
ROOT=$(cd "$(dirname "$0")/.." && pwd)
WORK=$(mktemp -d)
trap 'rm -rf "${WORK:?}"' EXIT
fail=0
url=https://repo.invalid/maven2/org/apache/maven/apache-maven/9.9.9/apache-maven-9.9.9-bin.zip

mkdir -p "$WORK/r/scripts" "$WORK/r/backend/.mvn/wrapper" "$WORK/bin"
cp "$ROOT/scripts/fetch-maven.sh" "$WORK/r/scripts/"
cp "$ROOT/backend/mvnw" "$WORK/r/backend/"
python3 - "$WORK" <<'EOF'
import sys, zipfile
work = sys.argv[1]
for name, text in (("good.zip", "test maven"), ("bad.zip", "other maven")):
    with zipfile.ZipFile(f"{work}/{name}", "w") as z:
        info = zipfile.ZipInfo("apache-maven-9.9.9/bin/mvn")
        info.external_attr = 0o755 << 16
        z.writestr(info, f'#!/bin/sh\necho "{text} $*"\n')
EOF
sum=$(sha256sum "$WORK/good.zip" | cut -d' ' -f1)
props() { printf '%s\n' "distributionUrl=$url" "$@" > "$WORK/r/backend/.mvn/wrapper/maven-wrapper.properties"; }
props "distributionSha256Sum=$sum"
# curl: a download copies $SERVE (fails without it) and is counted; a status query answers 200
cat > "$WORK/bin/curl" <<EOF
#!/bin/sh
case " \$* " in *" -I "*) printf 200; exit 0 ;; esac
echo x >> "$WORK/downloads"
[ -f "\$SERVE" ] || exit 22
while [ \$# -gt 0 ]; do [ "\$1" = -o ] && cp "\$SERVE" "\$2"; shift; done
EOF
printf '#!/bin/sh\n' > "$WORK/bin/sleep"
chmod +x "$WORK/bin/curl" "$WORK/bin/sleep"

run() { # run <archive served>: fetch-maven.sh with a fresh count of downloads; exit code in $rc, output in $WORK/out
  rm -f "$WORK/downloads"
  rc=0
  if ! SERVE="$WORK/$1" HOME="$WORK/home" PATH="$WORK/bin:$PATH" bash "$WORK/r/scripts/fetch-maven.sh" > "$WORK/out" 2>&1
  then rc=1; fi
}
downloads() { if [ -f "$WORK/downloads" ]; then wc -l < "$WORK/downloads" | tr -d ' '; else echo 0; fi; }
check() { # check <case> <condition...>
  local name=$1; shift
  if "$@"; then echo "ok: $name"; else echo "FAIL: $name"; cat "$WORK/out"; fail=1; fi
}
dists="$WORK/home/.m2/wrapper/dists/apache-maven-9.9.9"
cached="$WORK/home/.cache/dispofold-maven/apache-maven-9.9.9-bin.zip"

run good.zip
home=$(find "$dists" -mindepth 1 -maxdepth 1 -type d)
check "empty cache: one download, the wrapper takes the folder" \
  test "$rc" = 0 -a "$(downloads)" = 1 -a -x "$home/bin/mvn" -a "$(cat "$home/mvnw.url")" = "$url"
check "the real mvnw runs the installed Maven" \
  test "$(cd "$WORK/r/backend" && HOME="$WORK/home" ./mvnw -v)" = "test maven -v"

run good.zip
check "checked archive in the cache: no download" test "$rc" = 0 -a "$(downloads)" = 0 -a -x "$home/bin/mvn"

cp "$WORK/bad.zip" "$cached"
run good.zip
check "tampered archive in the cache: discarded and fetched again" \
  grep -q "another checksum: discarded" "$WORK/out"
check "  ... then the checked archive" test "$rc" = 0 -a "$(downloads)" = 1 -a "$(sha256sum "$cached" | cut -d' ' -f1)" = "$sum"

printf '#!/bin/sh\necho planted > "%s/planted"\n' "$WORK" > "$home/bin/mvn"
run good.zip
check "a planted folder of the wrapper: replaced, never run" \
  test "$rc" = 0 -a ! -e "$WORK/planted" -a "$(cd "$WORK/r/backend" && HOME="$WORK/home" ./mvnw -v)" = "test maven -v"

rm -f "$cached"
run bad.zip
check "downloads with another sum: fails after 5 attempts, no folder" \
  test "$rc" != 0 -a "$(downloads)" = 5 -a ! -e "$home" -a ! -e "$cached"
check "  ... and says why" grep -q "attempt 5 of 5; the archive has another checksum" "$WORK/out"

run missing.zip
check "failed downloads: fails after 5 attempts and says the address's status" \
  grep -q "attempt 5 of 5; the address answers now: 200)" "$WORK/out"

props
run good.zip
check "properties without the sum: fails" test "$rc" != 0
check "  ... and says why" grep -q "no distributionSha256Sum" "$WORK/out"

[ "$fail" = 0 ] || { echo "test-fetch-maven: FAILED"; exit 1; }
echo "test-fetch-maven: OK"
