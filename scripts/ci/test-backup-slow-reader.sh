#!/usr/bin/env bash
# The download of a full backup through the nginx of the frontend image, read slowly: nginx must pass it on as it
# comes (not buffer the file), so that the backend sees the slow reader (#77). A stand-in for the backend (Python)
# sends 300 MB in 64 KB pieces as the route /api/backup answers, with the header X-Accel-Buffering: no, and counts what
# it has sent; curl reads at 200 KB/s for 6 s. With a buffering proxy the stand-in would have sent the whole file
# at once, here it stays near what was read plus the socket buffers (a limit of 40 MB).
# Needs: docker, python3, curl. The nginx and its configuration are those of frontend/Dockerfile.
set -euo pipefail
cd "$(dirname "$0")/../.."
WORK=$(mktemp -d)
NAME="slow-reader-$$"
cleanup() {
  docker rm -f "$NAME" >/dev/null 2>&1 || true
  [ -z "${SERVER_PID:-}" ] || kill "$SERVER_PID" 2>/dev/null || true
  rm -rf "${WORK:?}"
}
trap cleanup EXIT
IMAGE=$(sed -n 's/^FROM \(nginxinc\/nginx-unprivileged[^ ]*\).*/\1/p' frontend/Dockerfile)
[ -n "$IMAGE" ] || { echo "no nginx image in frontend/Dockerfile"; exit 1; }
cat > "$WORK/server.py" <<'PY'
import http.server, sys
PIECE = b"x" * 65536
TOTAL = 300 * 1024 * 1024
class H(http.server.BaseHTTPRequestHandler):
    protocol_version = "HTTP/1.1"
    def do_POST(self):
        n = int(self.headers.get("Content-Length") or 0); self.rfile.read(n)
        self.send_response(200)
        self.send_header("Content-Type", "application/octet-stream")
        self.send_header("X-Accel-Buffering", "no")
        self.send_header("Content-Length", str(TOTAL))
        self.end_headers()
        sent = 0
        try:
            while sent < TOTAL:
                self.wfile.write(PIECE); sent += len(PIECE)
                open(sys.argv[2], "w").write(str(sent))
        except OSError:
            pass
    def log_message(self, *a): pass
http.server.ThreadingHTTPServer(("0.0.0.0", int(sys.argv[1])), H).serve_forever()
PY
PORT=$(python3 -c 'import socket; s=socket.socket(); s.bind(("",0)); print(s.getsockname()[1])')
echo 0 > "$WORK/sent"
python3 "$WORK/server.py" "$PORT" "$WORK/sent" &
SERVER_PID=$!
sed "s#http://backend:8080#http://host.docker.internal:$PORT#" frontend/nginx.conf > "$WORK/default.conf"
docker run -d --name "$NAME" --add-host host.docker.internal:host-gateway -p 127.0.0.1:0:8080 \
  -v "$WORK/default.conf:/etc/nginx/conf.d/default.conf:ro" -v "$PWD/frontend/rate-limit.conf:/etc/nginx/conf.d/00-rate-limit.conf:ro" \
  "$IMAGE" >/dev/null
HOSTPORT=$(docker port "$NAME" 8080/tcp | head -n 1 | sed 's/.*://')
for _ in $(seq 1 30); do curl -s -o /dev/null "http://127.0.0.1:$HOSTPORT/" && break; sleep 1; done
timeout 6 curl -s --limit-rate 200k -X POST -H 'Content-Type: application/json' -d '{}' -o /dev/null \
  "http://127.0.0.1:$HOSTPORT/api/backup" || true
sent=$(cat "$WORK/sent")
echo "slow reader: the backend stand-in sent $((sent / 1048576)) MB while curl read about $((6 * 200 / 1024)) MB in 6 s"
[ "$sent" -lt $((40 * 1048576)) ] || { echo "slow reader: FAILED, the proxy took the file ahead of the reader"; exit 1; }
[ "$sent" -gt 0 ] || { echo "slow reader: FAILED, nothing was sent"; exit 1; }
echo "slow reader: OK"
