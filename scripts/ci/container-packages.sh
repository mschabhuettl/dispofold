#!/usr/bin/env bash
# Installs packages in a fresh container of a distribution (flatpak/remote-test-container.sh), with apt-get (Debian,
# Ubuntu) or dnf (Fedora): a fresh package list right before the install, and both again if it fails, up to three
# tries with 2 and 4 minutes in between (scripts/ci/retry.sh), the lists emptied before each try. The Ubuntu
# archive is served by several servers that are not always in step: a list from one and a package from another give
# "404 Not Found" or "Mirror sync in progress" (on 16 December 2026 for about two hours, about every second try).
# A new try reaches other servers only by chance, so an entry that is missing for more than 20 minutes is not
# reliably caught by the retries either. With PACKAGE_MIRRORS (Ubuntu, flatpak/remote-test-container.sh) the third
# try therefore takes all suites from one mirror: the first one in that file (the runner's /etc/apt/apt-mirrors.txt),
# or, if it is missing, empty or holds no URL, Azure's mirror of the archive (amd64) or ports.ubuntu.com. Only the
# URIs of ubuntu.sources change: its Signed-By stays, apt checks the signatures of the lists as before. After the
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
    if [ "${RETRY_TRY:-1}" = 3 ] && [ -n "${PACKAGE_MIRRORS:-}" ]; then
      mirror=$(awk '!/^#/ && NF { print $1; exit }' "$PACKAGE_MIRRORS" 2> /dev/null) || mirror=
      if ! [[ "$mirror" =~ ^https?://[A-Za-z0-9.-]+(/[A-Za-z0-9._~-]+)*/?$ ]]; then
        case "$(dpkg --print-architecture)" in
          amd64) mirror=http://azure.archive.ubuntu.com/ubuntu/ ;;
          *) mirror=http://ports.ubuntu.com/ubuntu-ports/ ;;
        esac
      fi
      sources=${APT_SOURCES:-/etc/apt/sources.list.d}/ubuntu.sources
      [ -f "$sources" ] || { echo "container-packages: no $sources for the mirror"; exit 1; }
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
