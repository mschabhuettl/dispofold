#!/usr/bin/env bash
# Installs packages in a fresh container of a distribution (flatpak/remote-test-container.sh), with apt-get (Debian,
# Ubuntu) or dnf (Fedora): a fresh package list right before the install, and both again if it fails, up to three
# tries with 2 and 4 minutes in between (scripts/ci/retry.sh), the lists emptied before each try. The Ubuntu
# archive is served by several servers that are not always in step: a list from one and a package from another give
# "404 Not Found" or "Mirror sync in progress" (on 16 December 2026 for about two hours, about every second try).
# A new try reaches other servers only by chance, so an entry that is missing for more than 20 minutes is not
# reliably caught by the retries either; after the third failed try the step ends red with
# "package mirror not in sync after 3 attempts; external, re-run later".
# Usage: scripts/ci/container-packages.sh <package>...
# Environment (for scripts/ci/test-retry.sh): PACKAGE_PAUSES (default "120 240"), APT_LISTS (default
# /var/lib/apt/lists)
set -euo pipefail
if [ "${1:-}" = --once ]; then
  shift
  if command -v apt-get > /dev/null; then
    export DEBIAN_FRONTEND=noninteractive
    lists=${APT_LISTS:-/var/lib/apt/lists}
    rm -rf "${lists:?}"/*
    apt-get -o Acquire::Retries=3 update -qq > /dev/null
    apt-get -o Acquire::Retries=3 install -y -qq "$@" > /dev/null
  elif command -v dnf > /dev/null; then
    dnf clean all > /dev/null
    dnf -y -q install "$@" > /dev/null
  else
    echo "container-packages: neither apt-get nor dnf"
    exit 1
  fi
  exit 0
fi
"$(dirname "$0")/retry.sh" "${PACKAGE_PAUSES:-120 240}" "$0" --once "$@" \
  || { echo "::error::package mirror not in sync after 3 attempts; external, re-run later"; exit 1; }
