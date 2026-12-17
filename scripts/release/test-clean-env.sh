#!/usr/bin/env bash
# Test of the shell of the steps with a key (CLEAN in scripts/release/check-key-jobs.py, issue #72): started from an
# environment with what an earlier step could have written to $GITHUB_ENV (an exported function gpg, GNUPGHOME,
# PYTHONPATH, TMPDIR, HOME), the step sees only the variables of scripts/release/clean-env.py, a fixed PATH, HOME of
# the user's account and no function, and the keys arrive byte for byte (several lines, quotes, $, a trailing newline).
# The CI also runs a step with exactly this shell on the runner (job clean-env of .github/workflows/ci.yml).
# Usage: scripts/release/test-clean-env.sh
set -euo pipefail
ROOT=$(cd "$(dirname "$0")/../.." && pwd)
WORK=$(mktemp -d)
trap 'rm -rf "${WORK:?}"' EXIT
fail=0
check() { # check <case> <condition...>
  local name=$1; shift
  if "$@"; then echo "ok: $name"; else echo "FAIL: $name"; fail=1; fi
}
CLEAN=$(cd "$ROOT" && python3 -I -c 'import importlib.util as u, sys
s = u.spec_from_file_location("k", "scripts/release/check-key-jobs.py"); m = u.module_from_spec(s); s.loader.exec_module(m)
print(m.CLEAN)')
# the job of the CI runs a step with this very shell
check "ci.yml runs a step with the shell CLEAN" grep -qxF "        shell: $CLEAN" "$ROOT/.github/workflows/ci.yml"

key=$'-----BEGIN PGP PRIVATE KEY BLOCK-----\n\nlQ "quoted" \'single\' $HOME `x` \\n\n-----END PGP PRIVATE KEY BLOCK-----\n'
cat > "$WORK/step.sh" <<'EOF'
for v in UPDATE_SIGNING_KEY PACKAGES_GPG_KEY FLATPAK_GPG_KEY; do
  printf '%s %s\n' "$v" "$(printf '%s' "${!v}" | sha256sum | cut -d' ' -f1)"
done > "$RUNNER_TEMP/sums"
env -0 | tr '\0' '\n' | sed -n 's/^\([A-Za-z_][A-Za-z0-9_%]*\)=.*/\1/p' | sort > "$RUNNER_TEMP/names"
declare -F > "$RUNNER_TEMP/functions"
printf '%s\n' "$PATH" > "$RUNNER_TEMP/path"
printf '%s\n' "$HOME" > "$RUNNER_TEMP/home"
EOF
mkdir "$WORK/out"
read -r -a shell <<<"${CLEAN/\{0\}/$WORK/step.sh}"
(cd "$ROOT" && env -i PATH=/usr/bin:/bin HOME="$WORK/evil" TMPDIR="$WORK/evil" GNUPGHOME="$WORK/evil" \
  PYTHONPATH="$WORK/evil" 'BASH_FUNC_gpg%%=() { echo hijacked; }' RUNNER_TEMP="$WORK/out" \
  GITHUB_OUTPUT=/runner/output OWNER=Owner NAME=name UPDATE_SIGNING_KEY="$key" PACKAGES_GPG_KEY="$key" \
  FLATPAK_GPG_KEY="$key" "${shell[@]}") || { echo "FAIL: the step did not run"; exit 1; }

sum=$(printf '%s' "$key" | sha256sum | cut -d' ' -f1)
check "the keys arrive byte for byte" diff <(printf '%s\n' "FLATPAK_GPG_KEY $sum" "PACKAGES_GPG_KEY $sum" \
  "UPDATE_SIGNING_KEY $sum" | sort) <(sort "$WORK/out/sums")
# bash itself sets PWD, SHLVL and _; RUNNER_TEMP is where the step writes what it saw
check "only the variables of the allow list" diff <(printf '%s\n' FLATPAK_GPG_KEY GITHUB_OUTPUT HOME NAME OWNER \
  PACKAGES_GPG_KEY PATH PWD RUNNER_TEMP SHLVL UPDATE_SIGNING_KEY _) "$WORK/out/names"
check "no exported function" test ! -s "$WORK/out/functions"
check "a fixed PATH" test "$(cat "$WORK/out/path")" = /usr/sbin:/usr/bin:/sbin:/bin
check "HOME of the account, not of the environment" test "$(cat "$WORK/out/home")" = "$(getent passwd "$(id -u)" | cut -d: -f6)"
[ "$fail" = 0 ] || exit 1
echo "the steps with a key start with the allow list of scripts/release/clean-env.py alone"
