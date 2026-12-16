#!/usr/bin/env bash
# Self-test of the retries against outside servers, with stand-ins for the commands and no pauses:
# scripts/ci/retry.sh (tries and exit code) and scripts/ci/container-packages.sh with apt-get and with dnf (a fresh
# list before each install, the lists emptied before each try, red with the message after the third failure).
# shellcheck disable=SC2016,SC2034,SC2329 # the conditions in single quotes are evaluated by check()
set -euo pipefail
ROOT=$(cd "$(dirname "$0")/../.." && pwd)
WORK=$(mktemp -d)
trap 'rm -rf "${WORK:?}"' EXIT
fail=0
check() { if eval "$2"; then echo "ok    $1"; else echo "FAIL  $1"; fail=1; fi; }
calls() { if [ -f "$WORK/calls" ]; then wc -l < "$WORK/calls"; else echo 0; fi; }

# a command that fails until its call number reaches $SUCCEED_AT (0: never), with exit code 7
cat > "$WORK/flaky" <<'SH'
#!/usr/bin/env bash
echo "$*" >> "$CALLS"
n=$(wc -l < "$CALLS")
[ "$SUCCEED_AT" != 0 ] && [ "$n" -ge "$SUCCEED_AT" ] && exit 0
exit 7
SH
chmod +x "$WORK/flaky"
export CALLS=$WORK/calls
retry() {
  rm -f "$WORK/calls"
  code=0
  SUCCEED_AT=$1 "$ROOT/scripts/ci/retry.sh" "$2" "$WORK/flaky" x 2> "$WORK/err" || code=$?
}
retry 1 "0 0"
check "retry: success at once, one try" '[ "$code" = 0 ] && [ "$(calls)" = 1 ]'
retry 3 "0 0"
check "retry: success at the third of three tries" '[ "$code" = 0 ] && [ "$(calls)" = 3 ]'
retry 0 "0 0"
check "retry: three failures, the last exit code" '[ "$code" = 7 ] && [ "$(calls)" = 3 ] && grep -q "try 2 of 3" "$WORK/err"'
retry 4 "0 0 0"
check "retry: four pauses given, success at the fourth try" '[ "$code" = 0 ] && [ "$(calls)" = 4 ]'

# container-packages.sh: only stand-ins of the package tools in PATH, next to the few commands it needs
mkdir -p "$WORK/tools"
for c in bash rm sleep dirname wc ls grep touch; do ln -s "$(command -v "$c")" "$WORK/tools/$c"; done
stand_in() { # <name> <fail until call>: logs "<name> <arguments>" and the files in the lists
  mkdir -p "$WORK/bin-$1"
  cat > "$WORK/bin-$1/$1" <<SH
#!/usr/bin/env bash
echo "$1 \$* lists=\$(ls -A "\$APT_LISTS" | wc -l)" >> "\$CALLS"
case "\$*" in *install*) n=\$(grep -c install "\$CALLS"); [ "\$n" -ge "\$SUCCEED_AT" ] && [ "\$SUCCEED_AT" != 0 ] || exit 100 ;; esac
[ "$1" != apt-get ] || [ "\$*" = "\${*#*update}" ] || touch "\$APT_LISTS/list-\$RANDOM"
exit 0
SH
  chmod +x "$WORK/bin-$1/$1"
}
stand_in apt-get
stand_in dnf
packages() { # <tool> <install succeeds at try>
  rm -f "$WORK/calls"
  rm -rf "$WORK/lists"
  mkdir "$WORK/lists"
  touch "$WORK/lists/old"
  code=0
  PATH="$WORK/bin-$1:$WORK/tools" APT_LISTS=$WORK/lists PACKAGE_PAUSES="0 0" SUCCEED_AT=$2 \
    "$ROOT/scripts/ci/container-packages.sh" flatpak ostree > "$WORK/out" 2>&1 || code=$?
}
packages apt-get 1
check "apt: update with emptied lists, then install, once" \
  '[ "$code" = 0 ] && [ "$(calls)" = 2 ] && grep -q "^apt-get -o Acquire::Retries=3 update -qq lists=0$" "$WORK/calls" && grep -q "^apt-get -o Acquire::Retries=3 install -y -qq flatpak ostree lists=1$" "$WORK/calls"'
packages apt-get 3
check "apt: install fails twice, three updates each on emptied lists, green" \
  '[ "$code" = 0 ] && [ "$(grep -c "update -qq lists=0$" "$WORK/calls")" = 3 ] && [ "$(grep -c install "$WORK/calls")" = 3 ]'
packages apt-get 0
check "apt: three failures, red with the message" \
  '[ "$code" = 1 ] && [ "$(grep -c install "$WORK/calls")" = 3 ] && grep -qx "::error::package mirror not in sync after 3 attempts; external, re-run later" "$WORK/out"'
packages dnf 2
check "dnf: clean, install; again after a failure, green" \
  '[ "$code" = 0 ] && [ "$(grep -c "^dnf clean all" "$WORK/calls")" = 2 ] && [ "$(grep -c "^dnf -y -q install flatpak ostree" "$WORK/calls")" = 2 ]'
packages dnf 0
check "dnf: three failures, red with the message" \
  '[ "$code" = 1 ] && [ "$(grep -c install "$WORK/calls")" = 3 ] && grep -q "package mirror not in sync after 3 attempts" "$WORK/out"'
rm -f "$WORK/calls"
code=0
PATH="$WORK/tools" PACKAGE_PAUSES="0 0" "$ROOT/scripts/ci/container-packages.sh" flatpak > "$WORK/out" 2>&1 || code=$?
check "neither apt-get nor dnf: red" '[ "$code" = 1 ] && grep -q "neither apt-get nor dnf" "$WORK/out"'

exit "$fail"
