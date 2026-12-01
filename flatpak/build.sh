#!/usr/bin/env bash
# Builds the Flatpak from the manifest and runs the linter on the manifest, the metainfo file and the built
# repository, as Flathub does. The sources are downloaded first (--download-only), the build itself then runs
# without network (--disable-download; the manifest grants the build no network either).
# Writes flatpak/out/dispofold-<version>-<arch>.flatpak, a single-file bundle that takes the runtime from Flathub.
# Usage: flatpak/build.sh   (after flatpak/generate-sources.sh)
# Needs: flatpak and flatpak-builder with the flathub remote (user installation), org.flatpak.Builder from Flathub
# for the linter.
set -euo pipefail
ROOT=$(cd "$(dirname "$0")/.." && pwd)
cd "$ROOT"
ID=io.github.mschabhuettl.Dispofold
MANIFEST=flatpak/$ID.yml
VERSION=$(sed -n 's/^version = "\(.*\)"$/\1/p' desktop-shell/Cargo.toml | head -1)
ARCH=$(flatpak --default-arch)
builder() { flatpak-builder "$@"; }
lint() { flatpak run --command=flatpak-builder-lint org.flatpak.Builder "$@"; }

python3 flatpak/releases.py --check
for f in maven node cargo; do
  [ -s "flatpak/generated/$f-sources.json" ] || { echo "flatpak/generated/$f-sources.json missing: run flatpak/generate-sources.sh"; exit 1; }
done

# the runtime, SDK and extensions of the manifest
flatpak install --user -y --noninteractive flathub org.gnome.Platform//51 org.gnome.Sdk//51 \
  org.freedesktop.Sdk.Extension.openjdk21//26.08 org.freedesktop.Sdk.Extension.rust-stable//26.08 \
  org.freedesktop.Sdk.Extension.node22//26.08
builder --user --download-only --state-dir=.flatpak-builder flatpak/build-dir "$MANIFEST"
rm -rf flatpak/repo
builder --user --disable-download --force-clean --state-dir=.flatpak-builder --repo=flatpak/repo \
  --mirror-screenshots-url=https://dl.flathub.org/media/ flatpak/build-dir "$MANIFEST"
# the mirrored screenshots go into the repository, as on Flathub (the repository lint asks for them)
flatpak run --command=ostree org.flatpak.Builder commit --repo=flatpak/repo --canonical-permissions --branch="screenshots/$ARCH" flatpak/build-dir/screenshots

lint manifest "$MANIFEST"
lint appstream "flatpak/$ID.metainfo.xml"
lint repo flatpak/repo

mkdir -p flatpak/out
flatpak build-bundle --runtime-repo=https://dl.flathub.org/repo/flathub.flatpakrepo flatpak/repo \
  "flatpak/out/dispofold-$VERSION-$ARCH.flatpak" "$ID"
ls -l flatpak/out
