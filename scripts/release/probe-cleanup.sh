#!/usr/bin/env bash
# Deletes the draft of a dry run of the release workflow (docs/release.md, "Probelauf") and checks that it left no
# tag. Deletes only a release whose tag is exactly <tag>, starts with probe- and that is a draft, checked in the list
# and again on the release itself before the delete by its id; anything else (no probe- tag, a published release)
# stops with an error and is not touched. No draft (the run failed before it): nothing to delete.
# Usage: RELEASE_TOKEN=... scripts/release/probe-cleanup.sh <api-url> <owner/repo> <tag>
set -euo pipefail
API=${1:?api url}
REPO=${2:?owner/repo}
TAG=${3:?tag}
[[ "$TAG" =~ ^probe-[0-9]+$ ]] || { echo "dry run cleanup: $TAG is no tag of a dry run, nothing deleted" >&2; exit 1; }
HDR=$(mktemp)
trap 'rm -f "${HDR:?}"' EXIT
(umask 077 && printf 'Authorization: token %s\n' "${RELEASE_TOKEN:?RELEASE_TOKEN missing}" > "$HDR")
api() { curl -fsS -H @"$HDR" "$@"; }
# "<id> <draft>" of the release with exactly this tag (drafts are listed to users with write access)
check() { python3 -I -c '
import json, sys
tag, data = sys.argv[1], json.load(sys.stdin)
for r in data if isinstance(data, list) else [data]:
    if r.get("tag_name") == tag:
        print(r["id"], "draft" if r.get("draft") is True else "published")
        break
' "$TAG"; }
found=
for page in 1 2 3 4 5; do
  found=$(api "$API/repos/$REPO/releases?per_page=100&page=$page" | check)
  [ -z "$found" ] || break
done
if [ -z "$found" ]; then echo "dry run cleanup: no release $TAG, nothing to delete"; else
  read -r id state <<<"$found"
  [ "$state" = draft ] || { echo "dry run cleanup: release $TAG ($id) is not a draft, not touched" >&2; exit 1; }
  # once more on the release itself, by its id
  again=$(api "$API/repos/$REPO/releases/$id" | check)
  [ "$again" = "$id draft" ] || { echo "dry run cleanup: release $id is no longer the draft $TAG ($again), not touched" >&2; exit 1; }
  api -o /dev/null -X DELETE "$API/repos/$REPO/releases/$id"
  echo "dry run cleanup: draft $TAG ($id) deleted"
fi
# a draft creates no tag; none may be there
code=$(curl -sS -o /dev/null -w '%{http_code}' -H @"$HDR" "$API/repos/$REPO/git/refs/tags/$TAG")
[ "$code" = 404 ] || { echo "dry run cleanup: the repository has a tag $TAG (HTTP $code)" >&2; exit 1; }
echo "dry run cleanup: no tag $TAG in the repository"
