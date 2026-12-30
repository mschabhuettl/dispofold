#!/usr/bin/env bash
# Checks the package sources a release built, before it is published (docs/release.md, "Paketquellen"), with the
# public key of the repository only (packaging/repo/dispofold-packages.asc, no secret):
#   - InRelease, Release.gpg and repomd.xml.asc are signed by it; the site files (key, .repo, .sources) are the
#     ones of the repository
#   - the packages of <assets-dir> are exactly the two deb and two rpm files of <version>, each rpm signed by a key
#     of it (also for a patch of an older minor)
#   - rpm (unless RPM_BASE is empty, as for a patch of an older minor that keeps the newest version's source): every
#     package of the repodata is xml:base RPM_BASE plus a file of <assets-dir> with the same SHA-256
#   - apt: in a container of <deb-image>, the source from <assets-dir> as .../latest/download/ with the key file
#     installs dispofold <version>
#   - dnf: in a container of <rpm-image>, the source from <site-dir>/rpm loads its metadata (repo_gpgcheck=1)
# Usage: RPM_BASE=<url>/ scripts/release/check-release-sources.sh <deb-image> <rpm-image> <version> <assets-dir> <site-dir>
#   assets-dir: the files of the release (.deb, .rpm, apt lists); site-dir: what the release puts under packages/
set -euo pipefail
DEB_IMAGE=${1:?deb image}
RPM_IMAGE=${2:?rpm image}
VERSION=${3:?version}
ASSETS=$(cd "${4:?assets dir}" && pwd)
SITE=$(cd "${5:?site dir}" && pwd)
ROOT=$(cd "$(dirname "$0")/../.." && pwd)
KEY=$ROOT/packaging/repo/dispofold-packages.asc
PORT=${PORT:-8768}
URL=http://127.0.0.1:$PORT
WORK=$(mktemp -d)
NAME=dispofold-release-sources-$$
cleanup() {
  docker rm -f "$NAME" > /dev/null 2>&1 || true
  [ -z "${SERVER:-}" ] || kill "$SERVER" 2> /dev/null || true
  rm -rf "${WORK:?}"
}
trap cleanup EXIT

gpg --dearmor < "$KEY" > "$WORK/key.gpg"
gpgv --keyring "$WORK/key.gpg" "$ASSETS/InRelease" 2> /dev/null
gpgv --keyring "$WORK/key.gpg" "$ASSETS/Release.gpg" "$ASSETS/Release" 2> /dev/null
gpgv --keyring "$WORK/key.gpg" "$SITE/rpm/repodata/repomd.xml.asc" "$SITE/rpm/repodata/repomd.xml" 2> /dev/null
cmp "$KEY" "$SITE/dispofold.asc"
cmp "$ROOT/packaging/repo/dispofold.repo" "$SITE/dispofold.repo"
cmp "$ROOT/packaging/repo/dispofold.sources" "$SITE/dispofold.sources"
echo "ok: signed lists verify with the public key of the repository, site files are the repository's"
want=$(printf '%s\n' "Dispofold-$VERSION-linux-amd64.deb" "Dispofold-$VERSION-linux-arm64.deb" \
  "Dispofold-$VERSION-linux-x86_64.rpm" "Dispofold-$VERSION-linux-aarch64.rpm" | LC_ALL=C sort)
got=$(cd "$ASSETS" && find . -maxdepth 1 \( -name '*.deb' -o -name '*.rpm' \) -printf '%P\n' | LC_ALL=C sort)
[ "$got" = "$want" ] || { echo "packages of the release: ${got//$'\n'/ }; expected: ${want//$'\n'/ }"; exit 1; }
PUBLIC_KEY=$KEY "$ROOT/scripts/release/sign-rpm.sh" --check "$ASSETS"/*.rpm > /dev/null
echo "ok: exactly the two deb and two rpm files of $VERSION, each rpm signed by the key of the package sources"

if [ -n "${RPM_BASE:-}" ]; then
  python3 -I - "$SITE/rpm" "$ASSETS" "$RPM_BASE" <<'PY'
import gzip, hashlib, os, sys, xml.etree.ElementTree as ET
repo, assets, base = sys.argv[1:4]
ns = {"r": "http://linux.duke.edu/metadata/repo", "c": "http://linux.duke.edu/metadata/common"}
sha = lambda p: hashlib.sha256(open(p, "rb").read()).hexdigest()
md = ET.parse(os.path.join(repo, "repodata/repomd.xml")).getroot()
for d in md.findall("r:data", ns):
    path = os.path.join(repo, d.find("r:location", ns).get("href"))
    want = d.find("r:checksum", ns)
    if want.get("type") != "sha256" or sha(path) != want.text:
        sys.exit(f"{path}: checksum does not match repomd.xml")
primary = next(d for d in md.findall("r:data", ns) if d.get("type") == "primary")
root = ET.fromstring(gzip.open(os.path.join(repo, primary.find("r:location", ns).get("href"))).read())
packages = root.findall("c:package", ns)
if not packages:
    sys.exit("no package in the rpm source")
for p in packages:
    loc = p.find("c:location", ns)
    got_base = loc.get("{http://www.w3.org/XML/1998/namespace}base")
    href = loc.get("href")
    if got_base != base:
        sys.exit(f"{href}: xml:base {got_base}, expected {base}")
    asset = os.path.join(assets, href)
    if "/" in href or not os.path.isfile(asset):
        sys.exit(f"{base}{href} is not a file of the release")
    want = p.find("c:checksum", ns)
    if want.get("type") != "sha256" or sha(asset) != want.text:
        sys.exit(f"{href}: SHA-256 of the release's file differs from the rpm source")
    print(f"ok: {base}{href} is a file of the release with the same SHA-256")
PY
else
  echo "rpm source kept from the newest version: xml:base and files not checked against this release"
fi

# both sources from this machine: assets as .../latest/download/, the site as pages/packages/
mkdir -p "$WORK/srv/latest" "$WORK/srv/pages"
ln -s "$ASSETS" "$WORK/srv/latest/download"
ln -s "$SITE" "$WORK/srv/pages/packages"
python3 -I -m http.server "$PORT" --bind 127.0.0.1 -d "$WORK/srv" > /dev/null 2>&1 &
SERVER=$!
for _ in $(seq 50); do curl -fsS -o /dev/null "$URL/pages/packages/dispofold.asc" 2> /dev/null && break; sleep 0.2; done
run() { docker exec "$NAME" sh -c "$1"; }

# On a CI runner the image with retries and other ways in; elsewhere docker run pulls it
[ "${GITHUB_ACTIONS:-}" != true ] || "$ROOT/scripts/ci/pull-image.sh" "$DEB_IMAGE" "$RPM_IMAGE"
docker run -d --name "$NAME" --network host "$DEB_IMAGE" sleep infinity > /dev/null
sed "s|^URIs: .*|URIs: $URL/latest/download/|" "$ROOT/packaging/repo/dispofold.sources" > "$WORK/dispofold.sources"
run 'mkdir -p /etc/apt/keyrings'
docker cp "$KEY" "$NAME:/etc/apt/keyrings/dispofold.asc"
docker cp "$WORK/dispofold.sources" "$NAME:/etc/apt/sources.list.d/dispofold.sources"
run 'apt-get update -q > /dev/null && DEBIAN_FRONTEND=noninteractive apt-get install -y -q dispofold > /dev/null'
got=$(run "dpkg-query -W -f '\${Version}' dispofold")
[ "$got" = "$VERSION" ] || { echo "apt installed $got, expected $VERSION"; exit 1; }
echo "ok: apt installs $VERSION from the release's lists with the public key"
docker rm -f "$NAME" > /dev/null

docker run -d --name "$NAME" --network host "$RPM_IMAGE" sleep infinity > /dev/null
sed -e "s|^baseurl=.*|baseurl=$URL/pages/packages/rpm|" -e "s|^gpgkey=.*|gpgkey=$URL/pages/packages/dispofold.asc|" \
  "$ROOT/packaging/repo/dispofold.repo" > "$WORK/dispofold.repo"
docker cp "$WORK/dispofold.repo" "$NAME:/etc/yum.repos.d/dispofold.repo"
run 'dnf -y -q --setopt=skip_if_unavailable=False makecache --repo dispofold > /dev/null'
echo "ok: dnf loads the release's rpm source with repo_gpgcheck and the public key"
