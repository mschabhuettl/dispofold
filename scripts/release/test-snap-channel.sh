#!/usr/bin/env bash
# Tests scripts/release/snap-channel.sh in a throwaway repository with release tags.
set -euo pipefail
SCRIPT="$(cd "$(dirname "$0")" && pwd)/snap-channel.sh"
DIR=$(mktemp -d)
trap 'rm -rf "${DIR:?}"' EXIT
cd "$DIR"
git init -q
git -c user.name=t -c user.email=t@example.invalid commit -q --allow-empty -m t
for t in v1.2.0 v1.10.0 v1.10.1; do git tag "$t"; done
fail=0
check() {
  local got
  got=$(env -u GITHUB_ACTIONS "$SCRIPT" "$1" "$2" 2>/dev/null)
  if [ "$got" = "$3" ]; then echo "ok   $1 $2 -> '$got'"; else echo "FAIL $1 $2 -> '$got', expected '$3'"; fail=1; fi
}
check 1.10.2 edge edge            # next patch of the newest minor
check 1.11.0 candidate candidate  # new minor
check 1.10.1 edge edge            # rerun of the newest release
check 1.2.1 edge ""               # patch of an older minor: not to the channel
check 1.10.0 edge ""              # older than 1.10.1
for c in stable beta latest/edge ""; do
  if env -u GITHUB_ACTIONS "$SCRIPT" 1.10.2 "$c" >/dev/null 2>&1; then echo "FAIL accepted channel '$c'"; fail=1; else echo "ok   rejects channel '$c'"; fi
done
# an error of image-tags.sh (here: no tag of the version in a CI run) is an error, not "not the newest"
if GITHUB_ACTIONS=true "$SCRIPT" 1.10.2 edge >/dev/null 2>&1; then echo "FAIL untagged 1.10.2 in CI"; fail=1; else echo "ok   CI: no tag v1.10.2, refused"; fi
exit "$fail"
