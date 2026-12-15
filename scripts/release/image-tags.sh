#!/usr/bin/env bash
# Prints the tags a released version gets in the registries, one per line: always <version>; <major>.<minor> only
# when it is the highest patch of that minor; latest only when it is the highest version. Compares with the plain
# vMAJOR.MINOR.PATCH tags of the repository (the checkout needs them), so that a patch of an older minor moves
# neither latest nor a newer minor's tag.
# In a CI run the tag v<version> must be there (a checkout without tags would take any version as the newest);
# ALLOW_UNTAGGED=1 lifts that for a check with a version that has no tag.
# Usage: scripts/release/image-tags.sh <version>
set -euo pipefail
VERSION=${1:?version}
[[ "$VERSION" =~ ^[0-9]+\.[0-9]+\.[0-9]+$ ]] || { echo "not MAJOR.MINOR.PATCH: $VERSION" >&2; exit 1; }
MINOR=${VERSION%.*}
if [ -n "${GITHUB_ACTIONS:-}" ] && [ -z "${ALLOW_UNTAGGED:-}" ] && ! git rev-parse -q --verify "refs/tags/v$VERSION" > /dev/null; then
  echo "no tag v$VERSION in this checkout (fetch the tags)" >&2
  exit 1
fi
released=$( { git tag -l 'v*' | sed -n 's/^v\([0-9][0-9]*\.[0-9][0-9]*\.[0-9][0-9]*\)$/\1/p'; echo "$VERSION"; } | sort -V)
echo "$VERSION"
[ "$(grep "^${MINOR//./\\.}\.[0-9]*$" <<<"$released" | tail -n 1)" = "$VERSION" ] && echo "$MINOR"
[ "$(tail -n 1 <<<"$released")" = "$VERSION" ] && echo latest
exit 0
