#!/usr/bin/env bash
# Tests the package sources (docs/release.md, "Paketquellen") as a user meets them, in a container of a
# distribution: builds the apt and the rpm source for two versions, serves them on this machine (with the redirect
# of .../releases/latest/download/ like GitHub), adds the source with packaging/repo/dispofold.sources or
# dispofold.repo, installs the older version, updates to the newer one, and checks that a changed index or signed
# file is refused. Without a key in the environment it makes a throwaway one, and then also a second throwaway key
# for a change of key: lists signed with both, with the other key only, a client with both keys, an rpm signed with
# the other key.
# Usage: scripts/release/test-package-repo.sh <image> <old-version> <old-dir> <new-version> <new-dir>
#   image: a debian, ubuntu or fedora image (zypper of openSUSE ignores xml:base, the rpm source is for dnf);
#   the dirs hold the release's .deb and .rpm of this machine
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
  gpg --homedir "$GPG_HOMEDIR" --batch --quiet --passphrase '' \
    --quick-gen-key "Dispofold second throwaway key <second@dispofold.invalid>" rsa4096 sign never
  KEY_B=$(gpg --homedir "$GPG_HOMEDIR" --list-secret-keys --with-colons second@dispofold.invalid \
    | awk -F: '/^fpr/ && !f {f = $10} END {print f}')
  gpg --homedir "$GPG_HOMEDIR" --armor --export "$KEY_B" > "$WORK/key-b.asc"
  gpg --homedir "$GPG_HOMEDIR" --armor --export "$GPG_KEY_ID" "$KEY_B" > "$WORK/key-ab.asc"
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
# a changed file gets a later time, so that no client is told "not modified" within the same second
later() { sleep 1.1; touch "$@"; }
serve() { # <version>: the version that latest/download and the rpm source point at
  echo "$1" > "$WORK/latest"
  ln -sfn "$WORK/rpm-$1" "$SRV/pages/packages/rpm"
  # newer than anything a client fetched before (all versions were written within the same few seconds)
  later "$SRV/download/v$1"/* "$WORK/rpm-$1/repodata"/*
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

# On a CI runner the image with retries and other ways in; elsewhere docker run pulls it
[ "${GITHUB_ACTIONS:-}" != true ] || "$ROOT/scripts/ci/pull-image.sh" "$IMAGE"
docker run -d --name "$NAME" --network host "$IMAGE" sleep infinity > /dev/null
run() { docker exec "$NAME" sh -c "$1"; }
fails() { # <what> <pattern> <command>: the command must fail, for the reason the pattern (grep -E) names
  if run "$3" > "$WORK/out" 2>&1; then cat "$WORK/out"; echo "FAIL: $1 was accepted" >&2; exit 1; fi
  grep -qE "$2" "$WORK/out" || { cat "$WORK/out"; echo "FAIL: $1 refused, but not for '$2'" >&2; exit 1; }
  echo "ok: $1 refused ($(grep -m1 -E "$2" "$WORK/out"))"
}
works() { # <what> <command>
  run "$2" > "$WORK/out" 2>&1 || { cat "$WORK/out"; echo "FAIL: $1" >&2; exit 1; }
  echo "ok: $1"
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
  dnf)
    sed -e "s|^baseurl=.*|baseurl=$URL/pages/packages/rpm|" -e "s|^gpgkey=.*|gpgkey=$URL/pages/packages/dispofold.asc|" \
      "$ROOT/packaging/repo/dispofold.repo" > "$WORK/dispofold.repo"
    docker cp "$WORK/dispofold.repo" "$NAME:/etc/yum.repos.d/dispofold.repo"
    install='dnf -y -q install dispofold'
    update='dnf -y -q --refresh upgrade dispofold'
    # without skip_if_unavailable=False dnf only skips a source whose metadata fail the check
    refresh='dnf clean all > /dev/null && dnf -y --setopt=skip_if_unavailable=False makecache --repo dispofold'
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

# a changed index (a field changed, so only its hash no longer matches the signed list), then a changed signed
# list (a field outside the hashes changed, so only its signature no longer matches)
read -r -a idx <<<"$index"
for f in "${idx[@]}"; do cp -p "$f" "$f.bak"; done
case $kind in
  apt)
    sed -i 's/^Maintainer: /Maintainer: changed /' "$SRV/download/v$NEW/Packages"
    gzip -9n < "$SRV/download/v$NEW/Packages" > "$SRV/download/v$NEW/Packages.gz"
    index_error='Hash Sum mismatch|Hashes of expected file'
    signed_error='BADSIG'
    ;;
  dnf)
    zcat "${idx[0]}.bak" | sed 's|<summary>|<summary>changed |' | gzip -9n > "${idx[0]}"
    index_error='[Cc]hecksum'
    signed_error='Bad PGP signature|signature verification'
    ;;
esac
later "${idx[@]}"
fails "changed index" "$index_error" "$refresh"
for f in "${idx[@]}"; do cp "$f.bak" "$f"; done
later "${idx[@]}"
cp -p "$signed" "$WORK/signed.bak"
case $kind in
  apt) sed -i 's/^Label: Dispofold$/Label: Changed/' "$signed" ;;
  dnf) sed -i 's|<revision>\([0-9]*\)</revision>|<revision>1\1</revision>|' "$signed" ;;
esac
cmp -s "$signed" "$WORK/signed.bak" && { echo "FAIL: the signed list was not changed" >&2; exit 1; }
later "$signed"
fails "changed signed list" "$signed_error" "$refresh"
cp "$WORK/signed.bak" "$signed"
later "$signed"
works "source refreshes cleanly again" "$refresh"

if [ -n "${OWN_KEY:-}" ]; then
  # a change of key (docs/release.md, "Paketquellen"): A is the key of the client, B the other one
  sign_with() { # <key ids>: the signed lists of the newer version anew
    case $kind in
      apt) GPG_KEY_IDS=$1 "$HERE/apt-repo.sh" "$SRV/download/v$NEW" "$SRV/download/v$NEW" > /dev/null ;;
      dnf) gpg --homedir "$GPG_HOMEDIR" --batch --yes --quiet --local-user "$1" --armor --detach-sign \
             -o "$signed.asc" "$signed" ;;
    esac
    later "$SRV/download/v$NEW" "$WORK/rpm-$NEW/repodata"/*
  }
  client_keys() { # <armored key file>: the client's key file
    case $kind in
      apt) docker cp "$1" "$NAME:/etc/apt/keyrings/dispofold.asc" ;;
      dnf) cp "$1" "$SRV/pages/packages/dispofold.asc"; later "$SRV/pages/packages/dispofold.asc" ;;
    esac
  }
  case $kind in
    apt)
      sign_with "$GPG_KEY_ID $KEY_B"
      works "lists signed with both keys, client with the old key" "$refresh"
      sign_with "$KEY_B"
      fails "lists signed with the other key only" 'NO_PUBKEY|not signed' "$refresh"
      client_keys "$WORK/key-ab.asc"
      works "lists signed with the new key only, client with both keys" "$refresh"
      client_keys "$PUBLIC_KEY"
      sign_with "$GPG_KEY_ID"
      ;;
    dnf)
      # an rpm signed with the other key, in a source signed with the client's key
      rpm=$(ls "$SRV/download/v$NEW"/*.rpm)
      cp -p "$rpm" "$WORK/rpm.bak"
      rpmsign --delsign "$rpm" > /dev/null
      GPG_KEY_ID=$KEY_B PUBLIC_KEY=$WORK/key-b.asc "$HERE/sign-rpm.sh" "$rpm" > /dev/null
      "$HERE/rpm-repo.sh" "$SRV/download/v$NEW" "$WORK/rpm-$NEW" "$URL/download/v$NEW/" > /dev/null
      later "$WORK/rpm-$NEW/repodata"/*
      fails "rpm signed with the other key" 'GPG|[Ss]ignature|[Pp]ublic key|not installed' \
        "dnf clean all > /dev/null && dnf -y reinstall dispofold"
      cp -p "$WORK/rpm.bak" "$rpm"
      "$HERE/rpm-repo.sh" "$SRV/download/v$NEW" "$WORK/rpm-$NEW" "$URL/download/v$NEW/" > /dev/null
      later "$WORK/rpm-$NEW/repodata"/*
      sign_with "$KEY_B"
      fails "source signed with the other key only" 'signature|[Kk]ey' "$refresh"
      client_keys "$WORK/key-ab.asc"
      works "source signed with the new key only, key file with both keys" "$refresh"
      echo "keys in the rpm database: $(run "rpm -qa 'gpg-pubkey*'" | tr '\n' ' ')"
      ;;
  esac
fi
echo "package source on $IMAGE: install, update and refusals passed"
