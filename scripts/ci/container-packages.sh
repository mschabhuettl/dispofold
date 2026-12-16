#!/usr/bin/env bash
# Installs packages in a fresh container of a distribution (flatpak/remote-test-container.sh), with apt-get (Debian,
# Ubuntu) or dnf (Fedora): a fresh package list right before the install, and both again if it fails, up to three
# tries with 2 and 4 minutes in between (scripts/ci/retry.sh), the lists emptied before each try. The Ubuntu
# archive is served by several servers that are not always in step: a list from one and a package from another give
# "404 Not Found" or "Mirror sync in progress" (on 16 December 2026 for about two hours, about every second try).
# A new try reaches other servers only by chance, so an entry that is missing for more than 20 minutes is not
# reliably caught by the retries either. With PACKAGE_MIRRORS (Ubuntu, flatpak/remote-test-container.sh) the third
# try on amd64 therefore takes all suites of ubuntu.sources from one mirror: the first http URL in that file (the
# runner's /etc/apt/apt-mirrors.txt), or, if it is missing, empty or holds none, Azure's mirror of the archive.
# Plain http as the image's own sources: ca-certificates comes only with this install. Only the URIs change: the
# Signed-By stays, apt checks the signatures of the lists as before. Not on arm64 (the archive mirrors carry no
# arm64, and ports.ubuntu.com is already the image's source) and not without ubuntu.sources. After the
# third failed try the step ends red with "package mirror not in sync after 3 attempts; external, re-run later".
# The try that worked and its source are one line of the log.
# Usage: scripts/ci/container-packages.sh <package>...
# Environment: PACKAGE_MIRRORS (see above); for scripts/ci/test-retry.sh PACKAGE_PAUSES (default "120 240"),
# APT_LISTS (default /var/lib/apt/lists), APT_SOURCES (default /etc/apt/sources.list.d)
set -euo pipefail
if [ "${1:-}" = --once ]; then
  shift
  from="the standard sources"
  if command -v apt-get > /dev/null; then
    export DEBIAN_FRONTEND=noninteractive
    lists=${APT_LISTS:-/var/lib/apt/lists}
    sources=${APT_SOURCES:-/etc/apt/sources.list.d}/ubuntu.sources
    if [ "${RETRY_TRY:-1}" = 3 ] && [ -n "${PACKAGE_MIRRORS:-}" ] && [ -f "$sources" ] \
      && [ "$(dpkg --print-architecture)" = amd64 ]; then
      mirror=$(awk '!/^#/ && NF { print $1; exit }' "$PACKAGE_MIRRORS" 2> /dev/null) || mirror=
      if ! [[ "$mirror" =~ ^http://[A-Za-z0-9.-]+(/[A-Za-z0-9._~-]+)*/?$ ]]; then
        mirror=http://azure.archive.ubuntu.com/ubuntu/
      fi
      sed -i "s|^URIs:.*|URIs: $mirror|" "$sources"
      from="the mirror $mirror"
    fi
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
  echo "container-packages: installed at try ${RETRY_TRY:-1} of 3, from $from"
  exit 0
fi
"$(dirname "$0")/retry.sh" "${PACKAGE_PAUSES:-120 240}" "$0" --once "$@" \
  || { echo "::error::package mirror not in sync after 3 attempts; external, re-run later"; exit 1; }
