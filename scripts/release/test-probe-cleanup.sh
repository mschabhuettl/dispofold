#!/usr/bin/env bash
# Runs scripts/release/probe-cleanup.sh against a stand-in of the releases API on this machine: the draft of the dry
# run is deleted by its id and nothing else; a published release with the dry run's tag, a tag without probe-, a
# release that is no longer a draft on the second look and a tag in the repository stop it with nothing deleted.
# Then scripts/release/probe-artifacts.sh: every artefact of the run deleted but the self-test diagnostics, an
# artefact that stays and more artefacts than one page are errors.
# Usage: scripts/release/test-probe-cleanup.sh   Needs: python3, curl.
set -euo pipefail
HERE=$(cd "$(dirname "$0")" && pwd)
WORK=$(mktemp -d)
PORT=${PORT:-8769}
cleanup() { [ -z "${SERVER:-}" ] || kill "$SERVER" 2> /dev/null || true; rm -rf "${WORK:?}"; }
trap cleanup EXIT
# state.json: {"releases": [...], "single": {id: release} (what GET by id answers), "tags": [...]}; deletes are logged
python3 -I - "$PORT" "$WORK" <<'PY' &
import http.server, json, os, re, sys
port, work = int(sys.argv[1]), sys.argv[2]
def state():
    return json.load(open(os.path.join(work, "state.json")))
class H(http.server.BaseHTTPRequestHandler):
    def reply(self, code, body):
        data = json.dumps(body).encode()
        self.send_response(code); self.send_header("Content-Type", "application/json")
        self.send_header("Content-Length", str(len(data))); self.end_headers(); self.wfile.write(data)
    def do_GET(self):
        s = state()
        m = re.match(r"/repos/o/r/releases\?per_page=100&page=(\d+)\Z", self.path)
        if m:
            return self.reply(200, s["releases"] if m.group(1) == "1" else [])
        m = re.match(r"/repos/o/r/releases/(\d+)\Z", self.path)
        if m:
            single = s.get("single", {}).get(m.group(1))
            rel = single or next((r for r in s["releases"] if str(r["id"]) == m.group(1)), None)
            return self.reply(200, rel) if rel else self.reply(404, {})
        if self.path == "/repos/o/r/actions/runs/9/artifacts?per_page=100":
            gone = open(os.path.join(work, "deleted")).read().split() if os.path.exists(os.path.join(work, "deleted")) else []
            arts = [a for a in s.get("artifacts", [])
                    if s.get("stuck") or f"/repos/o/r/actions/artifacts/{a['id']}" not in gone]
            return self.reply(200, {"total_count": s.get("total", len(arts)), "artifacts": arts})
        m = re.match(r"/repos/o/r/git/ref/tags/(.+)\Z", self.path)
        if m and m.group(1) in s.get("tags", []):
            return self.reply(200, {"ref": "refs/tags/" + m.group(1)})
        self.reply(404, {})
    def do_DELETE(self):
        with open(os.path.join(work, "deleted"), "a") as f:
            f.write(self.path + "\n")
        self.send_response(204); self.end_headers()
    def log_message(self, *a):
        pass
http.server.ThreadingHTTPServer(("127.0.0.1", port), H).serve_forever()
PY
SERVER=$!
echo '{"releases": []}' > "$WORK/state.json"
for _ in $(seq 50); do curl -fsS -o /dev/null "http://127.0.0.1:$PORT/repos/o/r/releases?per_page=100&page=1" 2> /dev/null && break; sleep 0.2; done
run() { rm -f "$WORK/deleted"; RELEASE_TOKEN=x-token "$HERE/probe-cleanup.sh" "http://127.0.0.1:$PORT" o/r "$1" > "$WORK/out" 2>&1; }
deleted() { cat "$WORK/deleted" 2> /dev/null || true; }
real='{"tag_name": "v0.57.0", "id": 1, "draft": false}'
draft='{"tag_name": "v0.58.0", "id": 2, "draft": true}'

echo "{\"releases\": [$real, $draft, {\"tag_name\": \"probe-77\", \"id\": 3, \"draft\": true}]}" > "$WORK/state.json"
run probe-77 || { cat "$WORK/out"; echo "FAIL: the draft of the dry run was not deleted"; exit 1; }
[ "$(deleted)" = /repos/o/r/releases/3 ] || { deleted; echo "FAIL: deleted other than release 3"; exit 1; }
echo "ok: the draft probe-77 deleted by its id, the release v0.57.0 and the draft v0.58.0 untouched"

refused() { # <what> <tag> <reason>
  if run "$2"; then cat "$WORK/out"; echo "FAIL: $1 went through"; exit 1; fi
  [ -z "$(deleted)" ] || { deleted; echo "FAIL: $1 deleted something"; exit 1; }
  grep -q "$3" "$WORK/out" || { cat "$WORK/out"; echo "FAIL: $1 refused for another reason"; exit 1; }
  echo "ok: $1 refused, nothing deleted ($(tail -n 1 "$WORK/out"))"
}
echo "{\"releases\": [$real, {\"tag_name\": \"probe-77\", \"id\": 3, \"draft\": false}]}" > "$WORK/state.json"
refused "a published release with the dry run's tag" probe-77 'is not a draft'
echo "{\"releases\": [$real, $draft]}" > "$WORK/state.json"
refused "a tag without probe- (a real release)" v0.57.0 'no tag of a dry run'
refused "a tag without probe- (a draft)" v0.58.0 'no tag of a dry run'
echo "{\"releases\": [{\"tag_name\": \"probe-77\", \"id\": 3, \"draft\": true}],
  \"single\": {\"3\": {\"tag_name\": \"probe-77\", \"id\": 3, \"draft\": false}}}" > "$WORK/state.json"
refused "a draft published between the list and the second look" probe-77 'no longer the draft'
echo "{\"releases\": [{\"tag_name\": \"probe-77\", \"id\": 3, \"draft\": true}],
  \"single\": {\"3\": {\"tag_name\": \"v0.58.0\", \"id\": 3, \"draft\": true}}}" > "$WORK/state.json"
refused "a release whose tag changed before the second look" probe-77 'no longer the draft'

echo "{\"releases\": [$real], \"tags\": [\"probe-77\"]}" > "$WORK/state.json"
if run probe-77; then cat "$WORK/out"; echo "FAIL: a tag probe-77 in the repository went unnoticed"; exit 1; fi
grep -q 'has a tag probe-77' "$WORK/out" || { cat "$WORK/out"; echo "FAIL: another reason"; exit 1; }
echo "ok: a tag probe-77 in the repository is reported"
echo "{\"releases\": [$real]}" > "$WORK/state.json"
run probe-77 || { cat "$WORK/out"; echo "FAIL: no draft (run failed before it) is an error"; exit 1; }
[ -z "$(deleted)" ] || { echo "FAIL: deleted without a draft"; exit 1; }
echo "ok: no draft of the dry run: nothing deleted"

arts() { rm -f "$WORK/deleted"; RELEASE_TOKEN=x-token "$HERE/probe-artifacts.sh" "http://127.0.0.1:$PORT" o/r 9 > "$WORK/out" 2>&1; }
names='"deb-amd64", "deb-arm64", "rpm-unsigned-aarch64", "probe-rpm-unsigned-x86_64", "probe-package-repo",
  "windows-portable", "windows-setup", "snap-package-amd64", "snap-amd64-selftest", "bundle-flatpak-x86_64",
  "Dispofold-0.57.0-windows-x64-msix", "macos-selftest", "linux-arm64-selftest", "flatpak-x86_64-selftest",
  "flatpak-aarch64-selftest"'
list=$(python3 -I -c 'import json, sys; print(json.dumps([{"id": i + 1, "name": n} for i, n in enumerate(json.loads("[" + sys.argv[1] + "]"))]))' "$names")
echo "{\"releases\": [], \"artifacts\": $list}" > "$WORK/state.json"
arts || { cat "$WORK/out"; echo "FAIL: artefacts of the dry run not deleted"; exit 1; }
[ "$(deleted | wc -l)" = 11 ] || { deleted; echo "FAIL: not the 11 package artefacts deleted"; exit 1; }
for keep in 12 13 14 15; do
  ! grep -qx "/repos/o/r/actions/artifacts/$keep" "$WORK/deleted" || { echo "FAIL: diagnostics $keep deleted"; exit 1; }
done
grep -qx /repos/o/r/actions/artifacts/9 "$WORK/deleted" || { echo "FAIL: the snap self-test (a folder of unknown files) kept"; exit 1; }
echo "ok: 11 artefacts of the dry run deleted (packages, snap self-test), the 4 self-test diagnostics kept"
echo "{\"releases\": [], \"artifacts\": $list, \"stuck\": true}" > "$WORK/state.json"
if arts; then cat "$WORK/out"; echo "FAIL: an artefact that stays went unnoticed"; exit 1; fi
grep -q 'still there: deb-amd64' "$WORK/out" || { cat "$WORK/out"; echo "FAIL: another reason"; exit 1; }
echo "ok: an artefact that stays after the delete is an error"
echo "{\"releases\": [], \"artifacts\": $list, \"total\": 150}" > "$WORK/state.json"
if arts; then cat "$WORK/out"; echo "FAIL: a second page went unnoticed"; exit 1; fi
[ -z "$(deleted)" ] || { echo "FAIL: deleted with a second page"; exit 1; }
grep -q 'more artefacts than one page' "$WORK/out" || { cat "$WORK/out"; echo "FAIL: another reason"; exit 1; }
echo "ok: more artefacts than one page refused, nothing deleted"
