#!/usr/bin/env bash
# Self-test of scripts/ci/apt-sources.sh on a folder of sources like a runner image has: the Ubuntu archive stays
# (deb822 and one-line, ports too), the Microsoft source, a PPA, a deb822 source elsewhere and a host that only looks
# like the archive go, comments do not
# count, a file with both stops it and stays, a missing folder is nothing to do.
# shellcheck disable=SC2016 # the conditions in single quotes are evaluated by check()
set -euo pipefail
ROOT=$(cd "$(dirname "$0")/../.." && pwd)
WORK=$(mktemp -d)
trap 'rm -rf "${WORK:?}"' EXIT
D=$WORK/sources.list.d
mkdir "$D"
cat > "$D/ubuntu.sources" <<'EOF'
Types: deb
URIs: http://azure.archive.ubuntu.com/ubuntu/
Suites: noble noble-updates noble-backports
Components: main universe restricted multiverse
Signed-By: /usr/share/keyrings/ubuntu-archive-keyring.gpg

Types: deb
URIs: http://security.ubuntu.com/ubuntu/
Suites: noble-security
Components: main universe restricted multiverse
EOF
echo 'deb [arch=arm64] http://ports.ubuntu.com/ubuntu-ports noble main' > "$D/ports.list"
echo 'deb [arch=amd64,armhf,arm64 signed-by=/usr/share/keyrings/microsoft.gpg] https://packages.microsoft.com/ubuntu/24.04/prod noble main' > "$D/microsoft-prod.list"
printf '# deb http://archive.ubuntu.com/ubuntu noble main\ndeb https://ppa.launchpadcontent.net/git-core/ppa/ubuntu noble main\n' > "$D/git-core.list"
printf 'Types: deb\nURIs: https://cli.example.org/packages\nSuites: stable\nComponents: main\n' > "$D/other.sources"
printf '# only a comment\n' > "$D/empty.list"
echo 'deb http://archivexubuntu.com/ubuntu noble main' > "$D/look-alike.list"
fail=0
check() { if eval "$2"; then echo "ok    $1"; else echo "FAIL  $1"; fail=1; fi; }

out=$("$ROOT/scripts/ci/apt-sources.sh" "$D")
echo "$out"
check "the Ubuntu archive stays (deb822)" '[ -f "$D/ubuntu.sources" ]'
check "the Ubuntu ports stay (one-line, with options)" '[ -f "$D/ports.list" ]'
check "a file without sources stays" '[ -f "$D/empty.list" ]'
check "the Microsoft source goes" '[ ! -e "$D/microsoft-prod.list" ]'
check "a PPA goes, its commented archive line does not count" '[ ! -e "$D/git-core.list" ]'
check "a deb822 source elsewhere goes" '[ ! -e "$D/other.sources" ]'
check "a host that only looks like the archive goes" '[ ! -e "$D/look-alike.list" ]'
check "each removal is named" '[ "$(grep -c "apt source removed" <<<"$out")" = 4 ]'

printf 'deb http://archive.ubuntu.com/ubuntu noble main\ndeb https://packages.microsoft.com/ubuntu/24.04/prod noble main\n' > "$D/mixed.list"
check "a file with both stops it and stays" '! "$ROOT/scripts/ci/apt-sources.sh" "$D" 2> /dev/null && [ -f "$D/mixed.list" ]'
check "a missing folder is nothing to do" '"$ROOT/scripts/ci/apt-sources.sh" "$WORK/none"'

[ "$fail" = 0 ] && echo "test-apt-sources: OK"
exit "$fail"
