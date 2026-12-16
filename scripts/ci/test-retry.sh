#!/usr/bin/env bash
# Self-test of the retries against outside servers, with stand-ins for the commands and no pauses:
# scripts/ci/retry.sh (tries and exit code) and scripts/ci/container-packages.sh with apt-get and with dnf (a fresh
# list before each install, the lists emptied before each try, red with the message after the third failure) and
# flatpak/lint.sh (again only when appid-url-not-reachable is the only error); the pauses of Maven in
# flatpak/generate-sources.sh, a fourth try only in the release run, which flatpak.yml tells it.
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

# flatpak/lint.sh: a stand-in of flatpak that prints the linter's answer for its call number (LINT_1, LINT_2, ...;
# an empty one is a clean lint) and fails with it
mkdir -p "$WORK/bin-lint"
cat > "$WORK/bin-lint/flatpak" <<'SH'
#!/usr/bin/env bash
echo "$*" >> "$CALLS"
n=$(wc -l < "$CALLS")
var=LINT_$n
[ -n "${!var:-}" ] || exit 0
printf '%s\n' "${!var}"
exit 1
SH
chmod +x "$WORK/bin-lint/flatpak"
url='{"errors": ["appid-url-not-reachable"], "info": ["appid-url-not-reachable: Tried https://github.com/x | Status: 504"]}'
other='{"errors": ["appstream-missing-screenshots"]}'
both='{"errors": ["appid-url-not-reachable", "appstream-missing-screenshots"]}'
lint() {
  rm -f "$WORK/calls"
  code=0
  env "$@" PATH="$WORK/bin-lint:$PATH" LINT_PAUSE=0 "$ROOT/flatpak/lint.sh" repo flatpak/repo > "$WORK/out" 2> "$WORK/err" || code=$?
}
lint LINT_1="$url" LINT_2="$url" LINT_3="$url" LINT_4="$url"
check "lint: only appid-url-not-reachable, three tries, red" '[ "$code" = 1 ] && [ "$(calls)" = 3 ] && grep -q "try 2 of 3" "$WORK/err"'
lint LINT_1="$url"
check "lint: only appid-url-not-reachable, clean at the second try, green" '[ "$code" = 0 ] && [ "$(calls)" = 2 ]'
lint LINT_1="$both" LINT_2=
check "lint: appid-url-not-reachable and another error, red at once" '[ "$code" = 1 ] && [ "$(calls)" = 1 ] && grep -q appstream-missing-screenshots "$WORK/out"'
lint LINT_1="$other" LINT_2=
check "lint: another error alone, red at once" '[ "$code" = 1 ] && [ "$(calls)" = 1 ]'
lint LINT_1="not json" LINT_2=
check "lint: an answer that is not JSON, red at once" '[ "$code" = 1 ] && [ "$(calls)" = 1 ]'
lint LINT_1=
check "lint: clean, once" '[ "$code" = 0 ] && [ "$(calls)" = 1 ] && grep -q "^run --command=flatpak-builder-lint org.flatpak.Builder repo flatpak/repo$" "$WORK/calls"'

# the pauses of Maven: the lines of flatpak/generate-sources.sh that choose them, run on their own
maven_pauses() { FLATPAK_RELEASE=$1 bash -c "$(grep -E '^(pauses=|if \[ "\$\{FLATPAK_RELEASE)' "$ROOT/flatpak/generate-sources.sh")"'; echo "$pauses"'; }
check "maven: three tries outside the release" '[ "$(maven_pauses "")" = "60 180" ] && [ "$(maven_pauses false)" = "60 180" ]'
check "maven: four tries in the release run" '[ "$(maven_pauses true)" = "60 180 300" ]'
check "maven: generate-sources.sh runs Maven with these pauses" \
  'grep -q "scripts/ci/retry.sh\" \"\$pauses\" ./mvnw" "$ROOT/flatpak/generate-sources.sh"'
check "maven: flatpak.yml hands the release input to the lists" \
  'grep -B3 "run: MAVEN_REPO=~/flatpak-m2 flatpak/generate-sources.sh" "$ROOT/.github/workflows/flatpak.yml" | grep -qF "FLATPAK_RELEASE: \${{ inputs.release }}"'

exit "$fail"
