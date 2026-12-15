#!/usr/bin/env bash
# Tests scripts/release/image-tags.sh in a throwaway repository with release tags.
set -euo pipefail
SCRIPT="$(cd "$(dirname "$0")" && pwd)/image-tags.sh"
DIR=$(mktemp -d)
trap 'rm -rf "${DIR:?}"' EXIT
cd "$DIR"
git init -q
git -c user.name=t -c user.email=t@example.invalid commit -q --allow-empty -m t
for t in v0.9.0 v0.10.0 v0.10.1 v1.0.0 v1.2.0 v1.10.0 v2.0.0-rc1 latest; do git tag "$t"; done
fail=0
check() {
  local got
  got=$(env -u GITHUB_ACTIONS "$SCRIPT" "$1" | tr '\n' ' ')
  if [ "$got" = "$2" ]; then echo "ok   $1 -> $got"; else echo "FAIL $1 -> '$got', expected '$2'"; fail=1; fi
}
check 1.10.1 "1.10.1 1.10 latest "  # next patch of the newest minor
check 1.11.0 "1.11.0 1.11 latest "  # new minor; 1.10.0 is not taken for 1.1x
check 1.10.0 "1.10.0 1.10 latest "  # rerun of the newest release (its tag exists)
check 1.2.1 "1.2.1 1.2 "            # patch of an older minor: no latest
check 0.10.0 "0.10.0 "              # older than 0.10.1: neither
check 1.0.1 "1.0.1 1.0 "            # 1.0 must not match 1.0x or 10.x
check 2.0.0 "2.0.0 2.0 latest "     # a pre-release tag does not count
if "$SCRIPT" 1.2 >/dev/null 2>&1; then echo "FAIL accepted 1.2"; fail=1; else echo "ok   rejects 1.2"; fi
# in a CI run the version needs its tag, unless ALLOW_UNTAGGED is set
if GITHUB_ACTIONS=true "$SCRIPT" 1.10.1 >/dev/null 2>&1; then echo "FAIL untagged 1.10.1 in CI"; fail=1; else echo "ok   CI: no tag v1.10.1, refused"; fi
if [ "$(GITHUB_ACTIONS=true "$SCRIPT" 1.10.0 | tr '\n' ' ')" = "1.10.0 1.10 latest " ]; then echo "ok   CI: tagged 1.10.0"; else echo "FAIL CI: tagged 1.10.0"; fail=1; fi
if [ "$(GITHUB_ACTIONS=true ALLOW_UNTAGGED=1 "$SCRIPT" 1.10.1 | tr '\n' ' ')" = "1.10.1 1.10 latest " ]; then echo "ok   CI: ALLOW_UNTAGGED"; else echo "FAIL CI: ALLOW_UNTAGGED"; fail=1; fi
exit "$fail"
