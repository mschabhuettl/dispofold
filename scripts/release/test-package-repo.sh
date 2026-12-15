#!/usr/bin/env bash
# Tests the package sources (docs/release.md, "Paketquellen") as a user meets them, in a container of a
# distribution: builds the apt and the rpm source for two versions, serves them on this machine (with the redirect
# of .../releases/latest/download/ like GitHub), adds the source with packaging/repo/dispofold.sources or
# dispofold.repo, installs the older version, updates to the newer one, and checks that a changed index or signed
# file is refused. Without a key in the environment it makes a throwaway one.
# Usage: scripts/release/test-package-repo.sh <image> <old-version> <old-dir> <new-version> <new-dir>
#   image: a debian, ubuntu, fedora or opensuse image; the dirs hold the release's .deb and .rpm of this machine
# Environment (optional, all three or none): GPG_HOMEDIR, GPG_KEY_ID, PUBLIC_KEY (armored). Needs: docker, gpg,
#   apt-ftparchive, createrepo_c, rpmsign, python3.
set -euo pipefail
IMAGE=${1:?image}
OLD=${2:?old version}
OLD_DIR=$(cd "${3:?old dir}" && pwd)
NEW=${4:?new version}
NEW_DIR=$(cd "${5:?new dir}" && pwd)
HERE=$(cd "$(dirname "$0")" && pwd)
ROOT=$(cd "$HERE/../.." && pwd)
PORT=${PORT:-8765}
URL=http://127.0.0.1:$PORT
case "$IMAGE" in
  *debian* | *ubuntu*) kind=apt ;;
  *fedora*) kind=dnf ;;
  *opensuse*) kind=zypper ;;
  *) echo "unknown distribution: $IMAGE" >&2; exit 1 ;;
esac
WORK=$(mktemp -d)
NAME="dispofold-repo-test-$$"
cleanup() {
  docker rm -f "$NAME" > /dev/null 2>&1 || true
  [ -z "${SERVER:-}" ] || kill "$SERVER" 2> /dev/null || true
  [ -z "${OWN_KEY:-}" ] || gpgconf --homedir "$GPG_HOMEDIR" --kill all
  rm -rf "${WORK:?}"
}
trap cleanup EXIT

if [ -z "${GPG_KEY_ID:-}" ]; then
  OWN_KEY=1
  export GPG_HOMEDIR=$WORK/gnupg PUBLIC_KEY=$WORK/key.asc
  mkdir -m 700 "$GPG_HOMEDIR"
  gpg --homedir "$GPG_HOMEDIR" --batch --quiet --passphrase '' \
    --quick-gen-key "Dispofold throwaway test key <test@dispofold.invalid>" rsa4096 sign never
  GPG_KEY_ID=$(gpg --homedir "$GPG_HOMEDIR" --list-secret-keys --with-colons | awk -F: '/^fpr/ && !f {f = $10} END {print f}')
  export GPG_KEY_ID
  gpg --homedir "$GPG_HOMEDIR" --armor --export "$GPG_KEY_ID" > "$PUBLIC_KEY"
fi
: "${GPG_HOMEDIR:?}" "${PUBLIC_KEY:?}"

# The served tree: download/v<version>/ like the files of a release, pages/packages/ like the site.
SRV=$WORK/srv
mkdir -p "$SRV/pages/packages"
cp "$PUBLIC_KEY" "$SRV/pages/packages/dispofold.asc"
for v in "$OLD" "$NEW"; do
  [ "$v" = "$OLD" ] && src=$OLD_DIR || src=$NEW_DIR
  dir=$SRV/download/v$v
  mkdir -p "$dir"
  cp "$src"/*.deb "$src"/*.rpm "$dir/"
  # the copies, for releases before the signed packages (a package signed with this key stays as it is)
  "$HERE/sign-rpm.sh" "$dir"/*.rpm
  "$HERE/apt-repo.sh" "$dir" "$dir"
  "$HERE/rpm-repo.sh" "$dir" "$WORK/rpm-$v" "$URL/download/v$v/"
done
serve() { # <version>: the version that latest/download and the rpm source point at
  echo "$1" > "$WORK/latest"
  ln -sfn "$WORK/rpm-$1" "$SRV/pages/packages/rpm"
}
serve "$OLD"
python3 -I - "$SRV" "$WORK/latest" "$PORT" <<'PY' &
import functools, http.server, sys
root, latest, port = sys.argv[1], sys.argv[2], int(sys.argv[3])
class Handler(http.server.SimpleHTTPRequestHandler):
    def redirect(self):
        prefix = "/latest/download/"
        if not self.path.startswith(prefix):
            return False
        version = open(latest).read().strip()
        self.send_response(302)
        self.send_header("Location", f"/download/v{version}/" + self.path[len(prefix):].lstrip("./"))
        self.end_headers()
        return True
    def do_GET(self):
        self.redirect() or super().do_GET()
    def do_HEAD(self):
        self.redirect() or super().do_HEAD()
    def log_message(self, *args):
        pass
http.server.ThreadingHTTPServer(("127.0.0.1", port), functools.partial(Handler, directory=root)).serve_forever()
PY
SERVER=$!
for _ in $(seq 50); do curl -fsS -o /dev/null "$URL/pages/packages/dispofold.asc" 2> /dev/null && break; sleep 0.2; done

docker run -d --name "$NAME" --network host "$IMAGE" sleep infinity > /dev/null
run() { docker exec "$NAME" sh -c "$1"; }
fails() { # <what> <command>: the command must fail
  if run "$2" > "$WORK/out" 2>&1; then cat "$WORK/out"; echo "FAIL: $1 was accepted" >&2; exit 1; fi
  echo "ok: $1 refused ($(grep -m1 -iE 'sign|hash|mismatch|verif|gpg|key' "$WORK/out" || tail -n 1 "$WORK/out"))"
}
case $kind in
  apt)
    sed "s|^URIs: .*|URIs: $URL/latest/download/|" "$ROOT/packaging/repo/dispofold.sources" > "$WORK/dispofold.sources"
    run 'mkdir -p /etc/apt/keyrings'
    docker cp "$PUBLIC_KEY" "$NAME:/etc/apt/keyrings/dispofold.asc"
    docker cp "$WORK/dispofold.sources" "$NAME:/etc/apt/sources.list.d/dispofold.sources"
    install='apt-get update -q && DEBIAN_FRONTEND=noninteractive apt-get install -y -q dispofold > /dev/null'
    version="dpkg-query -W -f '\${Version}' dispofold"
    update='apt-get update -q && DEBIAN_FRONTEND=noninteractive apt-get install -y -q --only-upgrade dispofold > /dev/null'
    refresh='rm -rf /var/lib/apt/lists/* && apt-get update -q'
    index="$SRV/download/v$NEW/Packages $SRV/download/v$NEW/Packages.gz"
    signed=$SRV/download/v$NEW/InRelease
    ;;
  dnf | zypper)
    sed -e "s|^baseurl=.*|baseurl=$URL/pages/packages/rpm|" -e "s|^gpgkey=.*|gpgkey=$URL/pages/packages/dispofold.asc|" \
      "$ROOT/packaging/repo/dispofold.repo" > "$WORK/dispofold.repo"
    if [ $kind = dnf ]; then
      docker cp "$WORK/dispofold.repo" "$NAME:/etc/yum.repos.d/dispofold.repo"
      install='dnf -y -q install dispofold'
      update='dnf -y -q --refresh upgrade dispofold'
      # without skip_if_unavailable=False dnf only skips a source whose metadata fail the check
      refresh='dnf clean all > /dev/null && dnf -y --setopt=skip_if_unavailable=False makecache --repo dispofold'
    else
      docker cp "$WORK/dispofold.repo" "$NAME:/etc/zypp/repos.d/dispofold.repo"
      install='zypper -n -v --gpg-auto-import-keys install dispofold > /tmp/zypper.out 2>&1 \
        || { grep -v -i preload /tmp/zypper.out | tail -n 40; grep -i dispofold /var/log/zypper.log | tail -n 40; exit 1; }'
      update='zypper -n refresh -f dispofold && zypper -n -q update dispofold'
      refresh='zypper -n refresh -f dispofold'
    fi
    version="rpm -q --qf '%{VERSION}' dispofold"
    index=$(ls "$WORK/rpm-$NEW"/repodata/*-primary.xml.*)
    signed=$WORK/rpm-$NEW/repodata/repomd.xml
    ;;
esac

run "$install"
got=$(run "$version"); [ "${got%%-*}" = "$OLD" ] || { echo "installed $got, expected $OLD" >&2; exit 1; }
echo "ok: $OLD installed from the source"
serve "$NEW"
run "$update"
got=$(run "$version"); [ "${got%%-*}" = "$NEW" ] || { echo "after the update $got, expected $NEW" >&2; exit 1; }
echo "ok: updated to $NEW"
run "$refresh" > /dev/null
echo "ok: source refreshes cleanly"

# a changed index (its hash no longer matches the signed list), then a changed signed list
for f in $index; do cp "$f" "$f.bak"; printf 'x' >> "$f"; done
fails "changed index" "$refresh"
for f in $index; do mv "$f.bak" "$f"; done
cp "$signed" "$WORK/signed.bak"
sed -i '0,/[0-9a-f]\{64\}/s/[0-9a-f]\{64\}/'"$(printf '0%.0s' $(seq 64))"'/' "$signed"
fails "changed signed list" "$refresh"
cp "$WORK/signed.bak" "$signed"
run "$refresh" > /dev/null
echo "package source on $IMAGE: install, update and refusals passed"
