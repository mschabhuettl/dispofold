#!/usr/bin/env bash
# Builds the Flatpak repository that the release puts on GitHub Pages (docs/release.md): the repository there so far
# (mirrored over HTTP with its signed summary checked), a new commit per bundle on top of it, static deltas, history
# pruned to the last KEEP releases, a signed summary, and next to it dispofold.flatpakrepo and dispofold.flatpakref.
# The bundles are the ones the CI built and self-tested; nothing is built again.
# Writes <out-dir>/repo, <out-dir>/dispofold.flatpakrepo, <out-dir>/dispofold.flatpakref.
# Usage: flatpak/publish-remote.sh <bundle-dir> <base-url> <out-dir>
#   base-url: where <out-dir> is served, e.g. https://example.github.io/dispofold/flatpak
# Environment: GPG_HOMEDIR and GPG_KEY_ID (the signing key), PUBLIC_KEY (its public part, a binary key file),
#   KEEP (releases kept, default 3), MAX_MB (largest allowed size, default 900), PULL_PAUSES (seconds before each
#   further try of the mirroring, default "30 60 120 240").
# Needs: flatpak, ostree, curl.
set -euo pipefail
RETRY=$(cd "$(dirname "$0")/.." && pwd)/scripts/ci/retry.sh
BUNDLES=$(cd "${1:?bundle directory}" && pwd)
BASE=${2:?base url}
BASE=${BASE%/}
OUT=${3:?output directory}
: "${GPG_HOMEDIR:?}" "${GPG_KEY_ID:?}" "${PUBLIC_KEY:?}"
KEEP=${KEEP:-3}
MAX_MB=${MAX_MB:-900}
ID=io.github.mschabhuettl.Dispofold
SIGN=(--gpg-sign="$GPG_KEY_ID" --gpg-homedir="$GPG_HOMEDIR")

mkdir -p "$OUT"
OUT=$(cd "$OUT" && pwd)
REPO=$OUT/repo
rm -rf "${REPO:?}"
ostree init --repo="$REPO" --mode=archive-z2
WORK=$(mktemp -d)
trap 'rm -rf "${WORK:?}"' EXIT

# the repository so far: only "not there" (404) starts a new one; any other answer or a bad signature stops here.
# GitHub Pages answers 503 now and then: curl asks again after a 429, a 5xx or a timeout (pauses 1 to 32 s), and the
# mirroring, which ostree ends at the first 503, goes on from what it has after longer pauses.
status=$(curl -sS --retry 6 -o /dev/null -w '%{http_code}' "$BASE/repo/summary")
case "$status" in
  200)
    ostree --repo="$REPO" remote add --set=gpg-verify-summary=true --gpg-import="$PUBLIC_KEY" live "$BASE/repo/"
    # parents of the kept releases too, so that the new commits get deltas from them and the pruning counts right
    "$RETRY" "${PULL_PAUSES:-30 60 120 240}" ostree --repo="$REPO" pull --mirror --depth="$((KEEP - 1))" live
    ostree --repo="$REPO" remote delete live
    echo "mirrored: $(ostree --repo="$REPO" refs | tr '\n' ' ')"
    ;;
  404) echo "no repository at $BASE/repo yet: a new one" ;;
  *) echo "publish-remote: $BASE/repo/summary answered $status, stopping"; exit 1 ;;
esac

# the bundles into a scratch repository, then each as a new commit on top of the same ref here (its parent is the
# release before, which a bundle's own commit lacks)
ostree init --repo="$WORK/src" --mode=archive-z2
found=0
for b in "$BUNDLES"/*.flatpak; do
  [ -e "$b" ] || continue
  flatpak build-import-bundle --no-update-summary "$WORK/src" "$b"
  found=1
done
[ "$found" = 1 ] || { echo "publish-remote: no bundle in $BUNDLES"; exit 1; }
for ref in $(ostree --repo="$WORK/src" refs | grep "^app/$ID/"); do
  flatpak build-commit-from --no-update-summary "${SIGN[@]}" --src-repo="$WORK/src" "$REPO" "$ref"
  echo "$ref: $(ostree --repo="$REPO" rev-parse "$ref")"
done

# deltas, appstream, pruning to KEEP releases, and the signed summary last
flatpak build-update-repo "${SIGN[@]}" --title=Dispofold --default-branch=master --generate-static-deltas \
  --prune --prune-depth="$((KEEP - 1))" "$REPO"

KEY=$(base64 -w0 "$PUBLIC_KEY")
cat > "$OUT/dispofold.flatpakrepo" <<EOF
[Flatpak Repo]
Title=Dispofold
Url=$BASE/repo/
Homepage=${BASE%/flatpak}/
Comment=Dienstplanung, Desktop-Programm
GPGKey=$KEY
EOF
cat > "$OUT/dispofold.flatpakref" <<EOF
[Flatpak Ref]
Title=Dispofold
Name=$ID
Branch=master
Url=$BASE/repo/
SuggestRemoteName=dispofold
Homepage=${BASE%/flatpak}/
RuntimeRepo=https://dl.flathub.org/repo/flathub.flatpakrepo
IsRuntime=false
GPGKey=$KEY
EOF

size=$(du -sm "$OUT" | cut -f1)
echo "repository: $size MB, refs: $(ostree --repo="$REPO" refs | tr '\n' ' ')"
if [ "$size" -gt "$MAX_MB" ]; then
  echo "publish-remote: $size MB is more than $MAX_MB MB (GitHub Pages allows 1 GB), stopping"
  exit 1
fi
