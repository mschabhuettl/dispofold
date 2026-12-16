#!/usr/bin/env bash
# flatpak-builder-lint of org.flatpak.Builder with the given arguments (flatpak/build.sh). One of its checks asks
# another server: appid-url-not-reachable, its request to the project's page on github.com (a 504 there failed the
# build once). Only when that is the one and only error does it run again, up to three tries with 30 s in between;
# any other finding fails at once, and so does the third try. No exception for it in flatpak/lint-exceptions.json:
# the check stays.
# Usage: flatpak/lint.sh <arguments of flatpak-builder-lint>
# Needs: jq. Environment (for scripts/ci/test-retry.sh): LINT_PAUSE (default 30)
set -euo pipefail
for try in 1 2 3; do
  code=0
  out=$(flatpak run --command=flatpak-builder-lint org.flatpak.Builder "$@") || code=$?
  [ -z "$out" ] || printf '%s\n' "$out"
  [ "$code" = 0 ] && exit 0
  errors=$(jq -c '.errors' <<<"$out" 2> /dev/null) || errors=
  if [ "$errors" != '["appid-url-not-reachable"]' ] || [ "$try" = 3 ]; then
    exit "$code"
  fi
  echo "lint: the only error is appid-url-not-reachable (try $try of 3), again in ${LINT_PAUSE:-30} s" >&2
  sleep "${LINT_PAUSE:-30}"
done
