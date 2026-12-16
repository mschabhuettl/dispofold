#!/usr/bin/env bash
# Self-test of scripts/ci/apt-sources.sh on folders of sources like the runner images have: x86_64 Ubuntu 24.04 and
# 26.04 (deb822 with the runner's mirror list), 22.04 (the archive in sources.list), arm64 (ports.ubuntu.com). The
# archive stays, the Microsoft source, a PPA, a deb822 source elsewhere, a mirror list at another path and a host
# that only looks like the archive go, comments do not count, a file with both stops it and stays, no archive left
# stops it, a missing folder is nothing to do.
# shellcheck disable=SC2016 # the conditions in single quotes are evaluated by check()
set -euo pipefail
ROOT=$(cd "$(dirname "$0")/../.." && pwd)
WORK=$(mktemp -d)
trap 'rm -rf "${WORK:?}"' EXIT
fail=0
check() { if eval "$2"; then echo "ok    $1"; else echo "FAIL  $1"; fail=1; fi; }
# fresh <name>: an empty etc/apt with sources.list.d as $D
fresh() { mkdir -p "$WORK/$1/sources.list.d"; D=$WORK/$1/sources.list.d; }
microsoft() {
  echo 'deb [arch=amd64,armhf,arm64 signed-by=/usr/share/keyrings/microsoft.gpg] https://packages.microsoft.com/ubuntu/24.04/prod noble main' > "$D/microsoft-prod.list"
}
run() { "$ROOT/scripts/ci/apt-sources.sh" "$D"; }

fresh x86
cat > "$D/ubuntu.sources" <<'EOF'
Types: deb
URIs: mirror+file:/etc/apt/apt-mirrors.txt
Suites: resolute resolute-updates resolute-backports
Components: main universe restricted multiverse
Signed-By: /usr/share/keyrings/ubuntu-archive-keyring.gpg

Types: deb
URIs: mirror+file:/etc/apt/apt-mirrors.txt
Suites: resolute-security
Components: main universe restricted multiverse
EOF
microsoft
echo 'deb mirror+file:/etc/apt/other-mirrors.txt resolute main' > "$D/other-mirrors.list"
printf '# deb http://archive.ubuntu.com/ubuntu noble main\ndeb https://ppa.launchpadcontent.net/git-core/ppa/ubuntu noble main\n' > "$D/git-core.list"
printf 'Types: deb\nURIs: https://cli.example.org/packages\nSuites: stable\nComponents: main\n' > "$D/other.sources"
printf '# only a comment\n' > "$D/empty.list"
echo 'deb http://archivexubuntu.com/ubuntu noble main' > "$D/look-alike.list"
out=$(run)
echo "$out"
check "x86_64: the archive over the runner's mirror list stays (deb822)" '[ -f "$D/ubuntu.sources" ]'
check "a file without sources stays" '[ -f "$D/empty.list" ]'
check "the Microsoft source goes" '[ ! -e "$D/microsoft-prod.list" ]'
check "a mirror list at another path goes" '[ ! -e "$D/other-mirrors.list" ]'
check "a PPA goes, its commented archive line does not count" '[ ! -e "$D/git-core.list" ]'
check "a deb822 source elsewhere goes" '[ ! -e "$D/other.sources" ]'
check "a host that only looks like the archive goes" '[ ! -e "$D/look-alike.list" ]'
check "each removal is named" '[ "$(grep -c "apt source removed" <<<"$out")" = 5 ]'
printf 'deb http://archive.ubuntu.com/ubuntu noble main\ndeb https://packages.microsoft.com/ubuntu/24.04/prod noble main\n' > "$D/mixed.list"
check "a file with both stops it and stays" '! run 2> /dev/null && [ -f "$D/mixed.list" ]'

fresh jammy
echo 'deb http://azure.archive.ubuntu.com/ubuntu/ jammy main restricted' > "$D/../sources.list"
echo 'deb http://security.ubuntu.com/ubuntu jammy-security main' >> "$D/../sources.list"
microsoft
check "22.04: with the archive in sources.list, the Microsoft source goes and it ends with 0" \
  'run > /dev/null && [ ! -e "$D/microsoft-prod.list" ] && [ -f "$D/../sources.list" ]'

fresh arm
printf 'Types: deb\nURIs: http://ports.ubuntu.com/ubuntu-ports/\nSuites: noble noble-updates\nComponents: main universe\n' > "$D/ubuntu.sources"
microsoft
check "arm64: ports.ubuntu.com stays, the Microsoft source goes" \
  'run > /dev/null && [ -f "$D/ubuntu.sources" ] && [ ! -e "$D/microsoft-prod.list" ]'

fresh none
microsoft
check "no archive left stops it, with a message" \
  '! run > /dev/null 2> "$WORK/err" && grep -q "no source of the Ubuntu archive left" "$WORK/err"'
fresh commented
echo '# deb http://archive.ubuntu.com/ubuntu noble main' > "$D/../sources.list"
check "an archive line only as a comment in sources.list stops it" '! run > /dev/null 2>&1'

check "a missing folder is nothing to do" '"$ROOT/scripts/ci/apt-sources.sh" "$WORK/missing"'

[ "$fail" = 0 ] && echo "test-apt-sources: OK"
exit "$fail"
