#!/usr/bin/env bash
# Builds the Flatpak from the manifest and runs the linter on the manifest, the metainfo file and the built
# repository, as Flathub does. The sources are downloaded first (--download-only), the build itself then runs
# without network (--disable-download; the manifest grants the build no network either).
# Writes flatpak/out/dispofold-<version>-<arch>.flatpak, a single-file bundle that takes the runtime from Flathub.
# Usage: flatpak/build.sh   (after flatpak/generate-sources.sh)
# Needs: flatpak with the flathub remote (user installation) and org.flatpak.Builder from Flathub, whose
# flatpak-builder and flatpak-builder-lint run with the options of Flathub's own build (its flathub-build script:
# fixed source date, screenshots mirrored, full media URLs; not --sandbox, which allows no source outside the
# manifest's folder, as the checkout here is; Flathub's manifest takes it from git).
set -euo pipefail
# the builder in org.flatpak.Builder reaches the host's flatpak over the session bus, which a CI runner lacks
if [ -z "${DBUS_SESSION_BUS_ADDRESS:-}" ]; then
  exec dbus-run-session -- "$0" "$@"
fi
ROOT=$(cd "$(dirname "$0")/.." && pwd)
cd "$ROOT"
ID=io.github.mschabhuettl.Dispofold
MANIFEST=flatpak/$ID.yml
VERSION=$(sed -n 's/^version = "\(.*\)"$/\1/p' desktop-shell/Cargo.toml | head -1)
ARCH=$(flatpak --default-arch)
BUILDER=(flatpak run --env=FLATPAK_BINARY="$(command -v flatpak)" --env=FLATPAK_USER_DIR="$HOME/.local/share/flatpak"
  --command=flatpak-builder org.flatpak.Builder --user --disable-rofiles-fuse --override-source-date-epoch 1321009871)
lint() { "$ROOT/flatpak/lint.sh" "$@"; }

python3 flatpak/releases.py --check
for f in maven node cargo; do
  [ -s "flatpak/generated/$f-sources.json" ] || { echo "flatpak/generated/$f-sources.json missing: run flatpak/generate-sources.sh"; exit 1; }
done

# the runtime, SDK and extensions of the manifest; what is there after a failed try is not fetched again, here and
# with the sources below
"$ROOT/scripts/ci/retry.sh" "30 60 120" flatpak install --user -y --noninteractive flathub org.gnome.Platform//51 org.gnome.Sdk//51 \
  org.freedesktop.Sdk.Extension.openjdk21//26.08 org.freedesktop.Sdk.Extension.rust-stable//26.08 \
  org.freedesktop.Sdk.Extension.node22//26.08
rm -rf flatpak/build-dir
"$ROOT/scripts/ci/retry.sh" "60 120 240" "${BUILDER[@]}" --download-only --state-dir=.flatpak-builder flatpak/build-dir "$MANIFEST"
rm -rf flatpak/repo
"${BUILDER[@]}" --disable-download --force-clean --state-dir=.flatpak-builder --repo=flatpak/repo \
  --compose-url-policy=full flatpak/build-dir "$MANIFEST"
# The screenshots keep the URLs of the metainfo: a mirror on dl.flathub.org/media, as Flathub's lint wants it, only
# has files for apps on Flathub. So the lint of the repository runs with the two exceptions of
# flatpak/lint-exceptions.json (external screenshot URLs, no screenshots/<arch> ref); Flathub mirrors on its own.
lint manifest "$MANIFEST"
lint appstream "flatpak/$ID.metainfo.xml"
lint --exceptions --user-exceptions flatpak/lint-exceptions.json repo flatpak/repo
# every screenshot URL in the AppStream data of the bundle answers
urls=$(gunzip -c "flatpak/build-dir/files/share/app-info/xmls/$ID.xml.gz" | grep -o '<image[^>]*>[^<]*' | sed 's/.*>//')
[ -n "$urls" ] || { echo "no screenshot URLs in the AppStream data"; exit 1; }
for u in $urls; do
  curl -fsS -o /dev/null --retry 3 "$u" || { echo "screenshot URL does not answer: $u"; exit 1; }
done
echo "screenshot URLs: $(echo "$urls" | wc -l), all answer"

mkdir -p flatpak/out
flatpak build-bundle --runtime-repo=https://dl.flathub.org/repo/flathub.flatpakrepo flatpak/repo \
  "flatpak/out/dispofold-$VERSION-$ARCH.flatpak" "$ID"
ls -l flatpak/out
