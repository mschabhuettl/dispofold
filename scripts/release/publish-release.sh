#!/usr/bin/env bash
# Release of the current tag through the hosting's REST API, in three steps:
#   create          creates the release as a draft (or finds the existing one); run once, before any upload
#   upload <dir> [--allow-published]
#                   uploads the files of a directory to the draft; a release that is no longer a draft is refused,
#                   unless --allow-published (only for parts that are no condition of publish and may come after it,
#                   the snaps of snap-upload and the AppImage files of upload in appimage.yml)
#   publish         turns the draft into a published release; run after every upload job succeeded. It becomes the
#                   latest release only when its tag is the highest vMAJOR.MINOR.PATCH of the checkout (the tags must
#                   be fetched): a patch of an older minor leaves latest, and with it .../releases/latest/download/
#                   (the apt source), at the newest version.
# The upload address is the release's upload_url. UPLOAD_ORIGIN (optional, any URL) replaces its scheme and host, for
# a hosting whose public name must not be used for large uploads.
# Re-running a job replaces assets of the same name instead of failing; uploads go only into a draft (see upload).
# GitHub answers 5xx now and then: requests that may be repeated go again after a 429, a 5xx or a timeout (curl, pauses
# 1 to 32 s), an upload after 15, 60 and 180 s (UPLOAD_PAUSES, for test-release-upload.sh), the creation of the draft
# only after another look for it.
# If an upload is rejected as too large (HTTP 413), the file is uploaded in parts of 90 MB and the parts are
# added to the SHA-256 file. Join them with: cat <file>.part-* > <file>
# Usage: RELEASE_TOKEN=... scripts/release/publish-release.sh <api-url> <owner/repo> <tag>
#          create|upload <dir> [--allow-published]|publish
set -euo pipefail
API=${1:?api url}
REPO=${2:?owner/repo}
TAG=${3:?tag}
CMD=${4:?create, upload or publish}
# The token goes to curl in a header file, so that it never appears in a process listing.
HDR=$(mktemp)
trap 'rm -f "${HDR:?}"' EXIT
(umask 077 && printf 'Authorization: token %s\n' "${RELEASE_TOKEN:?RELEASE_TOKEN missing}" > "$HDR")

api() {
  curl -fsS --retry 6 -H @"$HDR" "$@"
}

# The release with this tag, drafts included (both hostings list drafts to users with write access).
find_release() {
  api "$API/repos/$REPO/releases?per_page=50&limit=50" | python3 -c '
import json, sys
for r in json.load(sys.stdin):
    if r.get("tag_name") == sys.argv[1]:
        print(json.dumps(r))
        break
' "$TAG"
}

field() {
  python3 -c 'import json, sys; print(json.load(sys.stdin)[sys.argv[1]])' "$1"
}

case "$CMD" in
  create)
    if [ -z "$(find_release)" ]; then
      # The notes are the section of the version in CHANGELOG.md (if any), then the pointer to the docs.
      body=$(python3 - "$TAG" <<'PY'
import json, pathlib, re, sys
tag = sys.argv[1]
log = pathlib.Path("CHANGELOG.md")
text = log.read_text(encoding="utf-8") if log.exists() else ""
section = re.search(r"^## " + re.escape(tag[1:]) + r" .*?\n(.*?)(?=^## |\Z)", text, re.S | re.M)
notes = section.group(1).strip() + "\n\n" if section else ""
if tag.startswith("probe-"):  # the draft of a dry run (docs/release.md, "Probelauf"): a pre-release, never latest
    print(json.dumps({"tag_name": tag, "name": f"Probelauf {tag[6:]}: nicht veröffentlichen", "draft": True,
                      "prerelease": True,
                      "body": "Probelauf des Release-Workflows, kein Release. Nicht veröffentlichen: Die Dateien sind mit "
                      "Wegwerf-Schlüsseln signiert und nicht weiterzugeben. Der Lauf löscht diesen Entwurf am Ende."}))
    sys.exit(0)
print(json.dumps({"tag_name": tag, "name": tag, "draft": True,
                  "body": notes + "Installation und Update: docs/betrieb.md\n\n"
                  "Wie die Programme gebaut werden und wie man Downloads und Update-Pakete prüft: [Code signing policy]"
                  "(https://github.com/mschabhuettl/dispofold/blob/main/docs/code-signing-policy.md)"}))
PY
)
      for pause in 15 60 180 ''; do
        api --retry 0 -o /dev/null -X POST -H 'Content-Type: application/json' -d "$body" "$API/repos/$REPO/releases" && break
        [ -n "$pause" ] || exit 1
        echo "release $TAG: not created, again in $pause s" >&2
        sleep "$pause"
        # an assignment of its own: a failed look stops here instead of a second draft
        there=$(find_release)
        [ -z "$there" ] || break
      done
    fi
    echo "release $TAG: draft ready"
    exit 0
    ;;
  publish)
    release=$(find_release)
    [ -n "$release" ] || { echo "release $TAG not found"; exit 1; }
    id=$(echo "$release" | field id)
    git rev-parse -q --verify "refs/tags/$TAG" > /dev/null || { echo "tag $TAG not in this checkout"; exit 1; }
    newest=$(git tag -l 'v*' | grep -E '^v[0-9]+\.[0-9]+\.[0-9]+$' | sort -V | tail -n 1)
    [ "$newest" = "$TAG" ] && latest=true || latest=false
    api -o /dev/null -X PATCH -H 'Content-Type: application/json' -d "{\"draft\":false,\"make_latest\":\"$latest\"}" \
      "$API/repos/$REPO/releases/$id"
    echo "release $TAG: published (latest: $latest)"
    exit 0
    ;;
  upload)
    DIR=${5:?assets directory}
    case "${6:-}" in
      "") ALLOW_PUBLISHED=false ;;
      --allow-published) ALLOW_PUBLISHED=true ;;
      *) echo "unknown option ${6}"; exit 2 ;;
    esac
    ;;
  *) echo "unknown command $CMD"; exit 2 ;;
esac

release=$(find_release)
[ -n "$release" ] || { echo "release $TAG not found; run create first"; exit 1; }
release_id=$(echo "$release" | field id)
# only into the draft: a published release keeps the files that were checked (docs/release.md, rerunning jobs)
if [ "$(echo "$release" | field draft)" != True ]; then
  [ "$ALLOW_PUBLISHED" = true ] || { echo "release $TAG is not a draft any more: nothing uploaded"; exit 1; }
  echo "release $TAG is published already: uploading anyway (--allow-published)"
fi
upload=$(echo "$release" | field upload_url)
upload=${upload%%\{*}
if [ -n "${UPLOAD_ORIGIN:-}" ]; then
  origin=$(echo "$UPLOAD_ORIGIN" | sed -E 's#^(https?://[^/]+).*#\1#')
  upload="$origin/${upload#*://*/}"
fi

# Deletes an existing asset with this name. Assets that carry their own API url are deleted there,
# the others through releases/<id>/assets/<asset id>.
remove_existing() {
  local name=$1 target
  target=$(api "$API/repos/$REPO/releases/$release_id" | python3 -c '
import json, sys
api, rel, name = sys.argv[1:4]
for a in json.load(sys.stdin).get("assets") or []:
    if a["name"] == name:
        print(a.get("url") or api + "/releases/" + rel + "/assets/" + str(a["id"]))
' "$API/repos/$REPO" "$release_id" "$name") || return 1
  if [ -n "$target" ]; then
    echo "replacing $name" >&2
    api -o /dev/null -X DELETE "$target" || return 1
  fi
}

# Prints the HTTP status of the upload (000 when the old asset could not be removed). Raw body first; a hosting
# that refuses it as a client error (4xx other than 413) gets the file as the form field "attachment".
send_once() {
  local file=$1 status
  remove_existing "$(basename "$file")" || { echo 000; return; }
  status=$(curl -sS -o /dev/null -w '%{http_code}' -X POST -H @"$HDR" -H 'Content-Type: application/octet-stream' \
    --data-binary "@$file" "$upload?name=$(basename "$file")")
  if [[ "$status" == 4* && "$status" != 413 ]]; then
    status=$(curl -sS -o /dev/null -w '%{http_code}' -X POST -H @"$HDR" -F "attachment=@$file" \
      "$upload?name=$(basename "$file")")
  fi
  echo "$status"
}

# send_once, again after a 429, a 5xx or no answer (send_once first removes what the failed try left)
send() {
  local status pause
  for pause in ${UPLOAD_PAUSES:-15 60 180} ''; do
    status=$(send_once "$1")
    [[ "$status" == 000 || "$status" == 429 || "$status" == 5* ]] && [ -n "$pause" ] || break
    echo "upload of $(basename "$1"): HTTP $status, again in $pause s" >&2
    sleep "$pause"
  done
  echo "$status"
}

found=("$DIR"/*SHA256SUMS.txt)
[ "${#found[@]}" = 1 ] && [ -f "${found[0]}" ] \
  || { echo "one SHA-256 file expected in $DIR, found: ${found[*]}"; exit 1; }
sums=${found[0]}
for file in "$DIR"/*; do
  [ "$file" = "$sums" ] && continue
  status=$(send "$file")
  if [ "$status" = 413 ]; then
    echo "$(basename "$file") is larger than the upload limit, uploading parts"
    split -b 90m -d "$file" "$file.part-"
    (cd "$DIR" && sha256sum "$(basename "$file")".part-* >> "$(basename "$sums")")
    for part in "$file".part-*; do
      status=$(send "$part")
      [ "$status" = 201 ] || { echo "upload of $(basename "$part") failed: HTTP $status"; exit 1; }
    done
  elif [ "$status" != 201 ]; then
    echo "upload of $(basename "$file") failed: HTTP $status"; exit 1
  fi
done
status=$(send "$sums")
[ "$status" = 201 ] || { echo "upload of $(basename "$sums") failed: HTTP $status"; exit 1; }
echo "release $TAG: assets uploaded"
