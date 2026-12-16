#!/usr/bin/env bash
# Installs the Maven of the wrapper (backend/mvnw) from its archive, checked against the distributionSha256Sum of
# backend/.mvn/wrapper/maven-wrapper.properties on every run. Run before the first ./mvnw in CI.
# The wrapper starts any folder it finds under ~/.m2/wrapper/dists without a check, and checks the sum only after a
# download of its own. So this script deletes that folder first, keeps only the archive (~/.cache/dispofold-maven,
# which the workflows may cache, also in a release), discards a cached archive with another checksum, and unpacks the
# checked archive into the folder the wrapper looks for. At the end the wrapper must report exactly that folder.
# Downloads: up to 5 attempts of at most 10 minutes each, waits up to 120 s (5 minutes in all); a failed attempt asks
# the address once more for the answer's status (429: Maven Central limits the requests per address).
set -euo pipefail
cd "$(dirname "$0")/../backend"
props=.mvn/wrapper/maven-wrapper.properties
url=$(sed -n 's/^distributionUrl=//p' "$props" | tr -d '[:space:]')
sum=$(sed -n 's/^distributionSha256Sum=//p' "$props" | tr -d '[:space:]')
[[ $sum =~ ^[0-9a-f]{64}$ ]] || { echo "$props: no distributionSha256Sum of 64 hex digits" >&2; exit 1; }
[ -z "${MVNW_REPOURL-}" ] || { echo "MVNW_REPOURL is set: the wrapper would use another address and folder" >&2; exit 1; }
command -v unzip >/dev/null || { echo "unzip is missing: the wrapper would fetch the .tar.gz, which has another sum" >&2; exit 1; }

# The folder the wrapper looks for: its own hash_string, taken from backend/mvnw, and its naming (MAVEN_HOME there)
eval "$(sed -n '/^hash_string()/,/^}/p' mvnw)"
name=${url##*/}
main=${name%.*}
main=${main%-bin}
home="${MAVEN_USER_HOME:-${HOME}/.m2}/wrapper/dists/$main/$(hash_string "$url")"
rm -rf "${home:?}"

sha256() { if command -v sha256sum >/dev/null; then sha256sum "$1"; else shasum -a 256 "$1"; fi | cut -d' ' -f1; }
cache="$HOME/.cache/dispofold-maven"
zip="$cache/$name"
mkdir -p "$cache"
if [ -f "$zip" ] && [ "$(sha256 "$zip")" != "$sum" ]; then
  echo "cached $name has another checksum: discarded" >&2
  rm -f "$zip"
fi
attempt=0
while [ ! -f "$zip" ]; do
  attempt=$((attempt + 1))
  if ! curl -fsSL --connect-timeout 30 --max-time 600 -o "$zip.part" "$url"; then
    if ! status=$(curl -sS --connect-timeout 30 --max-time 60 -o /dev/null -I -w '%{http_code}' "$url" 2>&1); then status="no answer: $status"; fi
    reason="the address answers now: ${status//$'\n'/ }"
  elif [ "$(sha256 "$zip.part")" != "$sum" ]; then
    reason="the archive has another checksum"
  else
    mv "$zip.part" "$zip"
    break
  fi
  rm -f "$zip.part"
  echo "Maven download failed (attempt $attempt of 5; $reason)" >&2
  [ "$attempt" -lt 5 ] || exit 1
  sleep $((attempt * 30))
done

tmp=$(mktemp -d)
trap 'rm -rf "${tmp:?}"' EXIT
unzip -q "$zip" -d "$tmp"
[ -f "$tmp/$main/bin/mvn" ] || { echo "$name holds no $main/bin/mvn" >&2; exit 1; }
printf '%s\n' "$url" > "$tmp/$main/mvnw.url"
mkdir -p "${home%/*}"
mv "$tmp/$main" "$home"
if ! MVNW_VERBOSE=true ./mvnw -B -q --version | grep -Fx "found existing MAVEN_HOME at $home" >/dev/null; then
  echo "the wrapper does not take $home: it would fetch Maven itself" >&2; exit 1
fi
echo "Maven from $name (SHA-256 $sum) in $home"
