#!/usr/bin/env bash
# Test of the Flatpak repository of the release (flatpak/publish-remote.sh) in a staging setup: a throwaway signing
# key made here and deleted at the end, a local HTTP server, and one publish per release given, in order, each on top
# of the one before (mirrored over HTTP as in the release). A user installation adds the source with the .flatpakref,
# installs the first release and updates with "flatpak update" after each further one; then a summary with a wrong
# signature is refused, an installation from a bundle moves to the source, and uninstalling
# leaves nothing. With SELFTEST=1 the installed program runs its self-test at the end (flatpak/smoke-test.sh does the same).
# Usage: flatpak/remote-test.sh <release-dir>...   (each directory holds the bundles of one release, oldest first)
# TEST_USER_DIR: see below. Needs: flatpak with network to Flathub (the runtime), ostree, gpg, python3, curl; for SELFTEST xvfb-run,
# dbus-run-session and jq.
set -euo pipefail
[ "$#" -ge 2 ] || { echo "usage: $0 <release-dir> <release-dir>..."; exit 1; }
ROOT=$(cd "$(dirname "$0")/.." && pwd)
ID=io.github.mschabhuettl.Dispofold
ARCH=$(flatpak --default-arch)
REF=app/$ID/$ARCH/master
RELEASES=()
for d in "$@"; do RELEASES+=("$(cd "$d" && pwd)"); done
WORK=$(mktemp -d)
SERVER=
# the data folders of the app (~/.var/app) below the test folder too
export HOME=$WORK/home
mkdir -p "$HOME"
cleanup() {
  [ -n "$SERVER" ] && kill "$SERVER" 2>/dev/null
  gpgconf --homedir "$WORK/gnupg" --kill all 2>/dev/null || true
  rm -rf "${WORK:?}"
}
trap cleanup EXIT
fail() { echo "remote-test: FAILED, $*"; exit 1; }

# the throwaway key: no passphrase, valid one day, never leaves this folder
export GPG_HOMEDIR=$WORK/gnupg
mkdir -m 700 "$GPG_HOMEDIR"
gpg --homedir "$GPG_HOMEDIR" --batch --passphrase '' --quick-gen-key "Dispofold staging test" rsa2048 sign 1d 2>/dev/null
GPG_KEY_ID=$(gpg --homedir "$GPG_HOMEDIR" --list-keys --with-colons | awk -F: '/^fpr/ {print $10; exit}')
export GPG_KEY_ID
export PUBLIC_KEY=$WORK/staging.gpg
gpg --homedir "$GPG_HOMEDIR" --export "$GPG_KEY_ID" > "$PUBLIC_KEY"

mkdir -p "$WORK/site"
PORT=$(python3 -c 'import socket; s = socket.socket(); s.bind(("127.0.0.1", 0)); print(s.getsockname()[1])')
python3 -m http.server --bind 127.0.0.1 --directory "$WORK/site" "$PORT" > "$WORK/http.log" 2>&1 &
SERVER=$!
BASE=http://127.0.0.1:$PORT/flatpak
for _ in $(seq 50); do curl -s -o /dev/null "http://127.0.0.1:$PORT/" && break; sleep 0.1; done

# one release published as the release job does: built aside, then put in place
publish() {
  rm -rf "$WORK/next"
  "$ROOT/flatpak/publish-remote.sh" "$1" "$BASE" "$WORK/next"
  rm -rf "$WORK/site/flatpak"
  mv "$WORK/next" "$WORK/site/flatpak"
}
served() { ostree --repo="$WORK/site/flatpak/repo" rev-parse "$REF"; }
installed() { flatpak --user info --show-commit "$ID"; }

# TEST_USER_DIR: a user installation to keep the runtime in between runs (left as found: Dispofold removed)
export FLATPAK_USER_DIR=${TEST_USER_DIR:-$WORK/user}
flatpak --user uninstall -y --noninteractive "$ID" > /dev/null 2>&1 || true
for r in $(flatpak --user remotes --columns=name | grep '^dispofold'); do flatpak --user remote-delete --force "$r"; done
"$ROOT/scripts/ci/retry.sh" "30 60 120" flatpak --user remote-add --if-not-exists flathub https://dl.flathub.org/repo/flathub.flatpakrepo

echo "== release 1: publish, install with the .flatpakref"
publish "${RELEASES[0]}"
"$ROOT/scripts/ci/retry.sh" "30 60 120" flatpak --user install -y --noninteractive "$BASE/dispofold.flatpakref"
flatpak --user remotes -d
[ "$(installed)" = "$(served)" ] || fail "installed commit is not the published one"
[ "$(flatpak --user info --show-origin "$ID")" = dispofold ] || fail "the source is not named dispofold"

for ((i = 1; i < ${#RELEASES[@]}; i++)); do
  echo "== release $((i + 1)): publish on top, flatpak update"
  before=$(installed)
  publish "${RELEASES[$i]}"
  asked=$(grep -c 'GET /flatpak/repo/deltas/' "$WORK/http.log" || true)
  flatpak --user update -y --noninteractive "$ID" | tee "$WORK/update.log"
  [ "$(grep -c 'GET /flatpak/repo/deltas/' "$WORK/http.log" || true)" -gt "$asked" ] \
    || fail "the update did not use the static delta from the release before"
  [ "$(installed)" = "$(served)" ] || fail "after the update the installed commit is not the published one"
  [ "$(installed)" != "$before" ] || fail "the update changed nothing"
done

echo "== history and size"
depth=$(ostree --repo="$WORK/site/flatpak/repo" log "$REF" | grep -c '^commit')
want=$(( ${#RELEASES[@]} < ${KEEP:-3} ? ${#RELEASES[@]} : ${KEEP:-3} ))
[ "$depth" = "$want" ] || fail "the history holds $depth releases, expected $want"
ls "$WORK/site/flatpak/repo/deltas" > /dev/null || fail "no static deltas"
du -sm "$WORK/site/flatpak"
flatpak --user remote-ls dispofold

echo "== a summary with a wrong signature is refused, by the client and by the next publish"
# (newer clients read the index summary.idx, older ones the summary: both changed, their signatures kept)
for f in summary summary.idx; do
  [ -e "$WORK/site/flatpak/repo/$f" ] && printf 'x' >> "$WORK/site/flatpak/repo/$f"
done
if flatpak --user update -y --noninteractive "$ID" > "$WORK/tampered.log" 2>&1 \
  && flatpak --user remote-ls dispofold >> "$WORK/tampered.log" 2>&1; then
  cat "$WORK/tampered.log"
  fail "a changed summary was accepted"
fi
grep -i -E 'gpg|signature|signed' "$WORK/tampered.log" || { cat "$WORK/tampered.log"; fail "refused, but not for the signature"; }
if PULL_PAUSES=0 "$ROOT/flatpak/publish-remote.sh" "${RELEASES[-1]}" "$BASE" "$WORK/next" > "$WORK/tampered-publish.log" 2>&1; then
  fail "a publish went on over a changed summary"
fi
rm -rf "$WORK/next"
# signed again, as the release writes it
rm -f "$WORK/site/flatpak/repo/summary" "$WORK/site/flatpak/repo/summary.idx"
flatpak build-update-repo --gpg-sign="$GPG_KEY_ID" --gpg-homedir="$GPG_HOMEDIR" --title=Dispofold \
  --default-branch=master "$WORK/site/flatpak/repo" > /dev/null
flatpak --user remote-ls dispofold > /dev/null || fail "the repository is not usable again"

echo "== an installation from a bundle moves to the source, its data kept"
flatpak --user uninstall -y --noninteractive "$ID"
flatpak --user remote-delete dispofold
first=("${RELEASES[0]}"/*-"$ARCH".flatpak)
flatpak --user install -y --noninteractive "${first[0]}"
mkdir -p "$HOME/.var/app/$ID/data"
echo kept > "$HOME/.var/app/$ID/data/marker"
# (install --reinstall with the .flatpakref says "already installed": the source first, then from it)
flatpak --user remote-add --if-not-exists dispofold "$BASE/dispofold.flatpakrepo"
flatpak --user install -y --noninteractive --reinstall dispofold "$ID"
[ "$(flatpak --user info --show-origin "$ID")" = dispofold ] || fail "still installed from the bundle"
[ "$(installed)" = "$(served)" ] || fail "after the move the installed commit is not the published one"
grep -q kept "$HOME/.var/app/$ID/data/marker" || fail "the data of the app are gone"

if [ "${SELFTEST:-}" = 1 ]; then
  echo "== self-test of the installed program"
  TMPDIR=$WORK/tmp
  export TMPDIR
  mkdir -p "$TMPDIR" "$WORK/selftest"
  cat > "$WORK/dispofold" <<SH
#!/bin/sh
exec flatpak run --user --filesystem="$TMPDIR" --filesystem="$WORK/selftest" $ID "\$@"
SH
  chmod +x "$WORK/dispofold"
  EXPECT_EDITION=flatpak "$ROOT/scripts/desktop/selftest-package.sh" "$WORK/dispofold" "$WORK/selftest"
fi

echo "== uninstall and remove the source"
origin=$(flatpak --user info --show-origin "$ID")
flatpak --user uninstall -y --noninteractive "$ID"
flatpak --user remote-delete "$origin"
! flatpak --user list --app | grep -q "$ID" || fail "still installed"
! flatpak --user remotes | grep -q "^$origin" || fail "the source is still there"
echo "remote-test: OK (${#RELEASES[@]} releases, $ARCH)"
