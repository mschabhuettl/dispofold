#!/usr/bin/env bash
# The version and the draft's tag of a dry run of the release workflow (docs/release.md, "Probelauf"): only from the
# default branch, the version committed there (backend/pom.xml, as scripts/release/set-version.sh writes it) and
# the tag probe-<run id>, which no release ever has. Writes version=, tag= and vtag= (the object of the tag
# v<version> on the remote now, or none) to GITHUB_OUTPUT (or stdout).
# Usage: GITHUB_REF=refs/heads/main GITHUB_RUN_ID=<id> scripts/release/probe-version.sh
set -euo pipefail
ROOT=$(cd "$(dirname "$0")/../.." && pwd)
fail() { echo "dry run: $*" >&2; exit 1; }
[ "${GITHUB_REF:-}" = refs/heads/main ] || fail "only from main, not from ${GITHUB_REF:-an unknown ref}"
[[ "${GITHUB_RUN_ID:-}" =~ ^[0-9]+$ ]] || fail "no run id"
# the version of the project: the first <version> after <artifactId>dispofold-backend</artifactId>
version=$(awk '/<artifactId>dispofold-backend<\/artifactId>/ {a = 1; next}
  a && /<version>/ {sub(/.*<version>/, ""); sub(/<\/version>.*/, ""); print; exit}' "$ROOT/backend/pom.xml")
[[ "$version" =~ ^(0|[1-9][0-9]*)\.(0|[1-9][0-9]*)\.(0|[1-9][0-9]*)$ ]] || fail "version '$version' is not x.y.z"
# the tag v<version> as the remote has it now (or none): the cleanup checks that the run left it as it was
vtag=$(git -C "$ROOT" ls-remote origin "refs/tags/v$version" | cut -f1)
printf 'version=%s\ntag=probe-%s\nvtag=%s\n' "$version" "$GITHUB_RUN_ID" "${vtag:-none}" >> "${GITHUB_OUTPUT:-/dev/stdout}"
echo "dry run of version $version, draft probe-$GITHUB_RUN_ID" >&2
