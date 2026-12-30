#!/usr/bin/env bash
# Runs "scripts/release/publish-release.sh upload <dir>" against a stand-in of the releases API on this machine:
# every file of <dir> must arrive, the SHA-256 file last; an upload into a release that is no longer a draft must
# be refused, and with --allow-published (snap-upload, the AppImage upload) go through; a directory with two SHA-256 files is refused
# before anything is uploaded; an upload answered with 502 goes again and arrives once; two folders one after the other each arrive with their own SHA-256 file last.
# Usage: scripts/release/test-release-upload.sh <dir>   Needs: python3, curl.
set -euo pipefail
DIR=$(cd "${1:?directory}" && pwd)
HERE=$(cd "$(dirname "$0")" && pwd)
WORK=$(mktemp -d)
PORT=${PORT:-8767}
cleanup() { [ -z "${SERVER:-}" ] || kill "$SERVER" 2> /dev/null || true; rm -rf "${WORK:?}"; }
trap cleanup EXIT
python3 -I - "$PORT" "$WORK" <<'PY' &
import http.server, json, os, sys, urllib.parse
port, work = int(sys.argv[1]), sys.argv[2]
class H(http.server.BaseHTTPRequestHandler):
    def reply(self, code, body):
        data = json.dumps(body).encode()
        self.send_response(code); self.send_header("Content-Type", "application/json")
        self.send_header("Content-Length", str(len(data))); self.end_headers(); self.wfile.write(data)
    def do_GET(self):
        if self.path.startswith("/repos/o/r/releases?"):
            draft = not os.path.exists(os.path.join(work, "published"))
            self.reply(200, [{"tag_name": "v0.0.0", "id": 1, "draft": draft,
                              "upload_url": f"http://127.0.0.1:{port}/upload{{?name,label}}"}])
        elif self.path == "/repos/o/r/releases/1":
            self.reply(200, {"assets": []})
        else:
            self.reply(404, {})
    def do_POST(self):
        length = int(self.headers.get("Content-Length", 0)); self.rfile.read(length)
        fail = os.path.join(work, "fail")  # answers 502 once
        if os.path.exists(fail):
            os.remove(fail)
            return self.reply(502, {})
        name = urllib.parse.parse_qs(urllib.parse.urlparse(self.path).query)["name"][0]
        with open(os.path.join(work, "uploaded"), "a") as f:
            f.write(name + "\n")
        self.reply(201, {})
    def log_message(self, *a):
        pass
http.server.ThreadingHTTPServer(("127.0.0.1", port), H).serve_forever()
PY
SERVER=$!
for _ in $(seq 50); do curl -fsS -o /dev/null "http://127.0.0.1:$PORT/repos/o/r/releases/1" 2> /dev/null && break; sleep 0.2; done
up() { RELEASE_TOKEN="test" "$HERE/publish-release.sh" "http://127.0.0.1:$PORT" o/r v0.0.0 upload "$DIR" "$@"; }
up
expected=$(for f in "$DIR"/*; do [[ "$f" == *SHA256SUMS.txt ]] || basename "$f"; done
  for f in "$DIR"/*SHA256SUMS.txt; do basename "$f"; done)
[ "$(cat "$WORK/uploaded")" = "$expected" ] || { echo "uploaded:"; cat "$WORK/uploaded"; echo "expected:"; echo "$expected"; exit 1; }
echo "ok: $(wc -l < "$WORK/uploaded") files uploaded, the SHA-256 file last"
rm "$WORK/uploaded"
touch "$WORK/fail"
UPLOAD_PAUSES="0 0" up > "$WORK/out" 2>&1 || { cat "$WORK/out"; echo "FAIL: an upload answered with 502 did not go again"; exit 1; }
grep -q 'HTTP 502, again' "$WORK/out" && [ "$(cat "$WORK/uploaded")" = "$expected" ] || { cat "$WORK/out" "$WORK/uploaded"; echo "FAIL: after a 502"; exit 1; }
echo "ok: an upload answered with 502 goes again, every file arrives once"
touch "$WORK/published"
if up > "$WORK/out" 2>&1; then cat "$WORK/out"; echo "FAIL: upload into a published release was accepted"; exit 1; fi
grep -q 'not a draft' "$WORK/out" || { cat "$WORK/out"; echo "FAIL: refused for another reason"; exit 1; }
echo "ok: upload into a published release refused"
rm "$WORK/uploaded"
up --allow-published > "$WORK/out" 2>&1 || { cat "$WORK/out"; echo "FAIL: --allow-published was refused"; exit 1; }
[ "$(cat "$WORK/uploaded")" = "$expected" ] || { echo "uploaded:"; cat "$WORK/uploaded"; exit 1; }
echo "ok: with --allow-published the upload into the published release goes through, the SHA-256 file last"
rm "$WORK/uploaded"
rm "$WORK/published"
mkdir "$WORK/two"
cp "$DIR"/* "$WORK/two/"
echo x > "$WORK/two/other-SHA256SUMS.txt"
if RELEASE_TOKEN="test" "$HERE/publish-release.sh" "http://127.0.0.1:$PORT" o/r v0.0.0 upload "$WORK/two" \
    > "$WORK/out" 2>&1; then
  cat "$WORK/out"; echo "FAIL: a directory with two SHA-256 files was uploaded"; exit 1
fi
grep -q 'one SHA-256 file expected' "$WORK/out" || { cat "$WORK/out"; echo "FAIL: refused for another reason"; exit 1; }
[ ! -e "$WORK/uploaded" ] || { echo "FAIL: uploaded before refusing:"; cat "$WORK/uploaded"; exit 1; }
echo "ok: a directory with two SHA-256 files is refused before any upload"
# two folders one after the other (the ARM upload: macOS and linux-arm64), each with its own SHA-256 file last
mkdir "$WORK/one" "$WORK/other"
echo a > "$WORK/one/Dispofold-0.0.0-a.bin"
echo b > "$WORK/other/Dispofold-0.0.0-b.bin"
(cd "$WORK/one" && sha256sum -- *.bin > dispofold-0.0.0-one-SHA256SUMS.txt)
(cd "$WORK/other" && sha256sum -- *.bin > dispofold-0.0.0-other-SHA256SUMS.txt)
for d in one other; do
  RELEASE_TOKEN="test" "$HERE/publish-release.sh" "http://127.0.0.1:$PORT" o/r v0.0.0 upload "$WORK/$d" > "$WORK/out" 2>&1 \
    || { cat "$WORK/out"; echo "FAIL: upload of the folder $d"; exit 1; }
done
want=$(printf '%s\n' Dispofold-0.0.0-a.bin dispofold-0.0.0-one-SHA256SUMS.txt Dispofold-0.0.0-b.bin \
  dispofold-0.0.0-other-SHA256SUMS.txt)
[ "$(cat "$WORK/uploaded")" = "$want" ] || { echo "uploaded:"; cat "$WORK/uploaded"; exit 1; }
echo "ok: two folders uploaded one after the other, each with its SHA-256 file last"
