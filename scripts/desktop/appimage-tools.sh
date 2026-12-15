#!/usr/bin/env bash
# The tools the AppImage bundler of the Tauri CLI downloads at build time, fetched here first at fixed versions
# and checked against the SHA-256 below (docs/release.md, "AppImage"). They go into the bundler's tool folder
# (~/.cache/tauri), where it takes them instead of downloading its own. With --check after the build: fails if
# the folder holds any other tool, e.g. because a newer CLI expects another linuxdeploy and downloaded it unchecked.
# The two linuxdeploy plugin scripts (gtk, gstreamer) are built into the CLI, whose npm package is pinned.
# Usage: scripts/desktop/appimage-tools.sh [--check]
set -euo pipefail
ARCH=$(uname -m)
TOOLS=${XDG_CACHE_HOME:-$HOME/.cache}/tauri
# name in the tool folder|url|sha256
case "$ARCH" in
  x86_64)
    LIST="AppRun-x86_64|https://github.com/tauri-apps/binary-releases/releases/download/apprun-old/AppRun-x86_64|f30140a43a0a59e46db21bdefdf749b9e9f2c6946e92afabbacf98b8ae73fb4f
linuxdeploy-07333c6-x86_64.AppImage|https://github.com/tauri-apps/binary-releases/releases/download/linuxdeploy-07333c6/linuxdeploy-x86_64.AppImage|36a2d7e274d12e1050d0e9ecfe11d339ed54720b2bec464c286d53f8b07f5c62
linuxdeploy-plugin-appimage.AppImage|https://github.com/linuxdeploy/linuxdeploy-plugin-appimage/releases/download/1-alpha-20250213-1/linuxdeploy-plugin-appimage-x86_64.AppImage|992d502a248e14ab185448ddf6f6e7d25558cb84d4623c354c3af350c25fccb3" ;;
  aarch64)
    LIST="AppRun-aarch64|https://github.com/tauri-apps/binary-releases/releases/download/apprun-old/AppRun-aarch64|072f17c0895a85c490282fe5395c5007e5fc75da727e553b3b8fb680feb11578
linuxdeploy-07333c6-aarch64.AppImage|https://github.com/tauri-apps/binary-releases/releases/download/linuxdeploy-07333c6/linuxdeploy-aarch64.AppImage|556ab80baa98e600aa80f0dcedfb70bca0e1ce7e9f147fb345be3fcc3e91b2b1
linuxdeploy-plugin-appimage.AppImage|https://github.com/linuxdeploy/linuxdeploy-plugin-appimage/releases/download/1-alpha-20250213-1/linuxdeploy-plugin-appimage-aarch64.AppImage|83c292149274965a865dcd44c135cfca8ba28c6b7de3eb628d4b8b5f248af17c" ;;
  *) echo "no AppImage tools for $ARCH"; exit 1 ;;
esac

if [ "${1:-}" = --check ]; then
  expected=$( { cut -d'|' -f1 <<<"$LIST"; echo linuxdeploy-plugin-gtk.sh; echo linuxdeploy-plugin-gstreamer.sh; } | sort)
  found=$(find "$TOOLS" -mindepth 1 -maxdepth 1 -printf '%f\n' | sort)
  [ "$found" = "$expected" ] || { echo "unexpected tools in $TOOLS:"; diff <(echo "$expected") <(echo "$found") || true; exit 1; }
  echo "AppImage tools: only the pinned ones"
  exit 0
fi

# a fresh folder: nothing left from an earlier build is taken unchecked
rm -rf "${TOOLS:?}"
mkdir -p "$TOOLS"
while IFS='|' read -r name url sha; do
  curl -fsSL --retry 3 -o "$TOOLS/$name.part" "$url"
  got=$(sha256sum "$TOOLS/$name.part" | cut -d' ' -f1)
  [ "$got" = "$sha" ] || { echo "$name: SHA-256 $got, expected $sha ($url)"; exit 1; }
  chmod +x "$TOOLS/$name.part"
  mv "$TOOLS/$name.part" "$TOOLS/$name"
done <<<"$LIST"
echo "AppImage tools fetched and checked ($ARCH)"
