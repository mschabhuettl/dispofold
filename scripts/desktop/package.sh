#!/usr/bin/env bash
# Builds the desktop delivery of Dispofold: the Tauri program window (desktop-shell/) with the bundled Java runtime
# and the Java application next to it.
# Usage: scripts/desktop/package.sh <version> linux|appimage|windows|macos <output-dir>
#   linux:   Dispofold-<version>-linux-amd64.deb and Dispofold-<version>-linux-x86_64.rpm (built on x86_64 Linux),
#            Dispofold-<version>-linux-arm64.deb and Dispofold-<version>-linux-aarch64.rpm (built on arm64 Linux)
#   appimage: Dispofold-<version>-linux-x86_64.AppImage or -aarch64.AppImage (the machine's architecture), with
#            WebKitGTK and GTK inside; the bundler's tools pinned by scripts/desktop/appimage-tools.sh
#   windows: Dispofold-<version>-windows-setup.exe (NSIS, per user) and Dispofold-<version>-windows-portable.zip,
#            cross-built on Linux with cargo-xwin
#   macos:   Dispofold-<version>-macos.dmg (built on a mac)
# Needs: JDK 21 (java on PATH, for Maven and the manifest), Node.js 22, Rust with cargo; Linux: the WebKitGTK 4.1
# development packages, rpmbuild; windows: the x86_64-pc-windows-msvc target, cargo-xwin 0.23.1, clang, lld,
# llvm, nsis, zip, osslsigncode, 7z. Downloads (JDKs, Windows SDK) are cached in $DISPOFOLD_CACHE (default ~/.cache/dispofold).
# DISPOFOLD_UPDATE_PUBLIC_KEY (optional, tests only): the public update key built in instead of the release key.
# The version of the program window, the application and the packages is <version>; macOS refuses a bundle version
# starting with 0, so 0.y.z is packaged there as 1.y.z (the application inside keeps 0.y.z).
set -euo pipefail
VERSION=${1:?version x.y.z}
TARGET=${2:?linux|appimage|windows|macos}
OUT=${3:?output directory}
[[ "$VERSION" =~ ^[0-9]+\.[0-9]+\.[0-9]+$ ]] || { echo "version must be x.y.z"; exit 1; }
ROOT=$(cd "$(dirname "$0")/../.." && pwd)
SHELL_DIR=$ROOT/desktop-shell
CACHE=${DISPOFOLD_CACHE:-$HOME/.cache/dispofold}
STAGE=$SHELL_DIR/stage/$TARGET
mkdir -p "$OUT"
OUT=$(cd "$OUT" && pwd)

case "$TARGET" in
  linux|appimage|windows) [ "$(uname -s)" = Linux ] || { echo "$TARGET packages are built on Linux"; exit 1; } ;;
  macos) [ "$(uname -s)" = Darwin ] || { echo "macos packages are built on a mac"; exit 1; } ;;
  *) echo "unknown target $TARGET"; exit 1 ;;
esac

# 1. Interface and desktop build of the backend (H2, loopback, launcher jar)
(cd "$ROOT/frontend" && npm ci --no-audit --no-fund && npm run build)
# Maven Central sometimes answers 429 (too many requests) or is away for a minute or two: up to five tries, the pauses
# growing to 120 s (5 minutes in all), the last one's exit code counts (Maven does not keep a 429 in the local
# repository, so a retry downloads again)
for try in 1 2 3 4 5; do
  code=0
  (cd "$ROOT/backend" && ./mvnw -B -q package -DskipTests -Dquarkus.profile=desktop \
    -Dquarkus.application.version="$VERSION" \
    ${DISPOFOLD_UPDATE_PUBLIC_KEY:+-Ddispofold.update.public-key="$DISPOFOLD_UPDATE_PUBLIC_KEY"}) || code=$?
  [ "$code" = 0 ] && break
  [ "$try" = 5 ] && exit "$code"
  echo "Maven failed (try $try of 5), again in $((try * 30)) s"
  sleep $((try * 30))
done

# 2. Program files next to the window: app/ (launcher, bundled application with its version file), runtime/
rm -rf "$STAGE"
mkdir -p "$STAGE/app"
cp "$ROOT/backend/target/dispofold-launcher.jar" "$STAGE/app/"
cp -r "$ROOT/backend/target/quarkus-app" "$STAGE/app/app"
# Version file of the bundled application (unsigned: the installed program is trusted)
java -cp "$STAGE/app/dispofold-launcher.jar" app.dispofold.desktop.update.SignTool manifest "$STAGE/app/app" "$VERSION" \
  "$STAGE/app/bundle.json"
"$ROOT/scripts/desktop/build-runtime.sh" "${TARGET/appimage/linux}" "$STAGE/runtime"

# 3. Package configuration: version and the files that go next to the program
bundle_version=$VERSION
[ "$TARGET" = macos ] && [[ "$VERSION" == 0.* ]] && bundle_version="1.${VERSION#0.}"
cat > "$STAGE/tauri.package.json" <<JSON
{
  "version": "$bundle_version",
  "bundle": {
    "resources": {
      "stage/$TARGET/runtime/": "runtime/",
      "stage/$TARGET/app/": "app/",
      "../LICENSE": "LICENSE",
      "../THIRD_PARTY.md": "THIRD_PARTY.md"
    }
  }
}
JSON

# 4. Program window and packages. No build paths in the binaries (panic locations, debug info).
cd "$SHELL_DIR"
npm ci --no-audit --no-fund
export RUSTFLAGS="--remap-path-prefix=$HOME/.cargo/registry/src=/cargo --remap-path-prefix=$(rustc --print sysroot)=/rust --remap-path-prefix=$ROOT=/src"
tauri() { npx tauri build --ci --config "$STAGE/tauri.package.json" "$@"; }
no_build_paths() { # no_build_paths <binary>
  if LC_ALL=C grep -a -q -F -e "$HOME" -e "$ROOT" "$1"; then echo "build paths found in $1"; exit 1; fi
}
case "$TARGET" in
  linux)
    tauri --bundles deb,rpm
    no_build_paths target/release/dispofold
    # the packages of the machine's architecture: amd64/x86_64 or arm64/aarch64
    case "$(uname -m)" in aarch64) deb=arm64 rpm=aarch64 ;; *) deb=amd64 rpm=x86_64 ;; esac
    cp target/release/bundle/deb/Dispofold_"${VERSION}_$deb".deb "$OUT/Dispofold-$VERSION-linux-$deb.deb"
    cp target/release/bundle/rpm/Dispofold-"${VERSION}-1.$rpm".rpm "$OUT/Dispofold-$VERSION-linux-$rpm.rpm"
    ;;
  appimage)
    "$ROOT/scripts/desktop/appimage-tools.sh"
    # LDAI_RUNTIME_FILE: the pinned AppImage runtime of appimage-tools.sh, instead of the newest download of
    # appimagetool. LINUXDEPLOY_EXCLUDED_LIBRARIES: libjvm.so is part of the bundled Java runtime
    # (runtime/lib/server), loaded by its java launcher; linuxdeploy, which follows the dependencies of every ELF
    # file in the AppImage, would look for it on the system.
    # (--verbose: the output of linuxdeploy in the log)
    appimage() {
      LDAI_RUNTIME_FILE=${XDG_CACHE_HOME:-$HOME/.cache}/dispofold/appimage-runtime-$(uname -m) \
        LINUXDEPLOY_EXCLUDED_LIBRARIES='libjvm.so' tauri --bundles appimage --verbose "$@"
      images=(target/release/bundle/appimage/Dispofold_"${VERSION}"_*.AppImage)
      [ "${#images[@]}" = 1 ] || { echo "expected one AppImage: ${images[*]}"; exit 1; }
    }
    appimage
    # a second time with the copyright file of each Ubuntu package whose libraries the first one bundles, and the
    # list of these packages with their versions (THIRD_PARTY.md); the build fails if one is missing
    "$ROOT/scripts/desktop/appimage-licences.sh" config "${images[0]}" "$STAGE/appimage-licences"
    appimage --config "$STAGE/appimage-licences/tauri.json"
    "$ROOT/scripts/desktop/appimage-licences.sh" check "${images[0]}"
    "$ROOT/scripts/desktop/appimage-tools.sh" --check
    no_build_paths target/release/dispofold
    cp "${images[0]}" "$OUT/Dispofold-$VERSION-linux-$(uname -m).AppImage"
    "$ROOT/scripts/desktop/check-appimage-runtime.py" \
      "${XDG_CACHE_HOME:-$HOME/.cache}/dispofold/appimage-runtime-$(uname -m)" "${images[0]}"
    ;;
  windows)
    # Windows SDK and CRT pinned; the cache is reused between builds
    export XWIN_CACHE_DIR=$CACHE/xwin XWIN_VERSION=17 XWIN_SDK_VERSION=10.0.26100 XWIN_CRT_VERSION=14.44.17.14
    # The setup carries Microsoft's WebView2 bootstrapper (tauri.conf.json: bundle.windows, embedBootstrapper) and
    # runs it where WebView2 is missing. The bundler takes it from its tools folder and downloads it from Microsoft
    # only if it is not there: fetched here from the same address, then its Authenticode signature checked against
    # Microsoft's root certificates (code signing 2011, time stamps 2010; from Microsoft's PKI, pinned by SHA-256),
    # with the revocation lists; the build stops on any other file, and if the setup carries another one.
    wv=${XDG_CACHE_HOME:-$HOME/.cache}/tauri/MicrosoftEdgeWebview2Setup.exe
    mkdir -p "$(dirname "$wv")"
    [ -f "$wv" ] || curl -fsSL --retry 3 -o "$wv" 'https://go.microsoft.com/fwlink/p/?LinkId=2124703'
    roots=$(mktemp)
    for r in MicRooCerAut2011_2011_03_22:847DF6A78497943F27FC72EB93F9A637320A02B561D0A91B09E87A7807ED7C61 \
      MicRooCerAut_2010-06-23:DF545BF919A2439C36983B54CDFC903DFA4F37D3996D8D84B4C31EEC6F3C163E; do
      der=$(mktemp)
      curl -fsSL --retry 3 -o "$der" "http://www.microsoft.com/pki/certs/${r%%:*}.crt"
      [ "$(sha256sum "$der" | cut -d' ' -f1 | tr a-f A-F)" = "${r#*:}" ] ||
        { echo "root certificate ${r%%:*}: not the pinned one" >&2; exit 1; }
      openssl x509 -inform DER -in "$der" >> "$roots"
      rm -f "$der"
    done
    # index 0: Microsoft's signature; the second one only carries the installer's tag
    sig=$(osslsigncode verify -in "$wv" -index 0 -CAfile "$roots" -TSA-CAfile "$roots" 2>&1) ||
      { echo "$sig"; echo "WebView2 bootstrapper $wv: no valid signature of Microsoft" >&2; exit 1; }
    grep -m1 'Subject: CN=Microsoft Corporation,O=Microsoft Corporation,' <<< "$sig" ||
      { echo "$sig"; echo "WebView2 bootstrapper $wv: not signed by Microsoft Corporation" >&2; exit 1; }
    rm -f "$roots"
    wv_sum=$(sha256sum "$wv" | cut -d' ' -f1)
    echo "WebView2 bootstrapper: signature of Microsoft valid, SHA-256 $wv_sum"
    tauri --runner cargo-xwin --target x86_64-pc-windows-msvc --bundles nsis
    rel=target/x86_64-pc-windows-msvc/release
    no_build_paths "$rel/dispofold.exe"
    cp "$rel/bundle/nsis/Dispofold_${VERSION}_x64-setup.exe" "$OUT/Dispofold-$VERSION-windows-setup.exe"
    in_setup=$(7z e -so "$OUT/Dispofold-$VERSION-windows-setup.exe" '$TEMP/MicrosoftEdgeWebview2Setup.exe' | sha256sum | cut -d' ' -f1)
    [ "$in_setup" = "$wv_sum" ] || { echo "the setup carries another WebView2 bootstrapper ($in_setup)" >&2; exit 1; }
    # Portable: the PORTABLE marker in the program folder keeps the data in daten/ next to the program
    zipdir=$(mktemp -d)
    trap 'rm -rf "${zipdir:?}"' EXIT
    mkdir -p "$zipdir/Dispofold"
    cp "$rel/dispofold.exe" "$ROOT/LICENSE" "$ROOT/THIRD_PARTY.md" "$zipdir/Dispofold/"
    cp -r "$STAGE/runtime" "$STAGE/app" "$zipdir/Dispofold/"
    printf 'Portable Installation: Daten liegen im Ordner daten/ neben dem Programm.\r\n' > "$zipdir/Dispofold/PORTABLE"
    rm -f "$OUT/Dispofold-$VERSION-windows-portable.zip"
    (cd "$zipdir" && zip -q -r -9 "$OUT/Dispofold-$VERSION-windows-portable.zip" Dispofold)
    ;;
  macos)
    tauri --bundles dmg
    no_build_paths target/release/dispofold
    cp target/release/bundle/dmg/Dispofold_"${bundle_version}"_*.dmg "$OUT/Dispofold-$VERSION-macos.dmg"
    ;;
esac
ls -l "$OUT"
