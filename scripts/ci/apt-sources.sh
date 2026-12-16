#!/usr/bin/env bash
# Before apt-get update on a CI runner: removes the package sources of the runner image that are not the Ubuntu
# archive (packages.microsoft.com and others), so that one that is unreachable or no longer signed cannot fail the
# update (issue #69); every package the workflows install comes from the Ubuntu archive. Looks at the files in
# /etc/apt/sources.list.d, one-line .list and deb822 .sources: a file whose sources are all elsewhere goes, a file
# with Ubuntu archive sources stays, a file with both stops it (it would take the archive with it). The archive is
# http(s) at archive, security or ports.ubuntu.com (and their subdomains, such as azure.archive.ubuntu.com), or the
# runner's own list of archive mirrors, mirror+file:/etc/apt/apt-mirrors.txt. If afterwards no archive source is
# left there or in /etc/apt/sources.list, it stops with the list of what is left, instead of an update without the
# archive. Nothing to do without the folder. Every apt-get update in .github/ comes right after it
# (scripts/check-repo.sh).
# Usage: scripts/ci/apt-sources.sh [<folder>]   (another folder than /etc/apt/sources.list.d: test-apt-sources.sh;
# its sources.list is then the one next to it)
set -euo pipefail
DIR=${1:-/etc/apt/sources.list.d}
SUDO=
[ -n "${1:-}" ] || [ "$(id -u)" = 0 ] || SUDO=sudo
[ -d "$DIR" ] || exit 0
UBUNTU='^(https?://([a-z0-9-]+[.])*(archive|security|ports)[.]ubuntu[.]com(/|$)|mirror[+]file:/etc/apt/apt-mirrors[.]txt$)'
# the URIs of the lines that are not comments: "deb [options] URI ..." and "URIs: URI ..."
uris() {
  awk '/^[[:space:]]*#/ { next }
    $1 ~ /^deb(-src)?$/ { i = 2; if ($i ~ /^\[/) { while ($i !~ /\]$/) i++; i++ } print $i }
    $1 == "URIs:" { for (i = 2; i <= NF; i++) print $i }' "$@"
}
archive() { awk -v re="$UBUNTU" '$0 ~ re { n++ } END { print n + 0 }'; }
shopt -s nullglob
for file in "$DIR"/*.list "$DIR"/*.sources; do
  found=$(uris "$file")
  [ -n "$found" ] || continue
  ubuntu=$(archive <<<"$found")
  total=$(wc -l <<<"$found")
  if [ "$ubuntu" = 0 ]; then
    echo "apt source removed (not the Ubuntu archive): $file ($(paste -sd' ' <<<"$found"))"
    $SUDO rm -f -- "$file"
  elif [ "$ubuntu" != "$total" ]; then
    echo "$file has sources of the Ubuntu archive and others: $(paste -sd' ' <<<"$found")" >&2
    exit 1
  fi
done
left=("$DIR"/*.list "$DIR"/*.sources)
[ ! -f "$(dirname "$DIR")/sources.list" ] || left+=("$(dirname "$DIR")/sources.list")
if [ "${#left[@]}" = 0 ] || [ "$(uris "${left[@]}" | archive)" = 0 ]; then
  echo "no source of the Ubuntu archive left in $DIR or the sources.list next to it:" >&2
  [ "${#left[@]}" = 0 ] || uris "${left[@]}" >&2
  exit 1
fi
