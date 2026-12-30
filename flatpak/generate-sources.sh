#!/usr/bin/env bash
# Writes the lists of the downloaded dependencies of the Flatpak build into flatpak/generated/ (needs the network):
#   maven-sources.json  every file of the Maven repository the desktop build of the backend uses (flatpak/maven-sources.py)
#   node-sources.json   the npm packages of frontend/package-lock.json (flatpak-node-generator), without the
#                       browsers of playwright
#   cargo-sources.json  the crates of desktop-shell/Cargo.lock (flatpak-cargo-generator)
# The two generators come from flatpak-builder-tools at a pinned commit, with their Python packages pinned too.
# Maven runs the backend's wrapper, the same Maven version as the archive in the manifest, with an empty local
# repository in a temporary copy of the backend; MAVEN_REPO names another local repository (the CI keeps one per
# set of inputs in its cache, so that Maven Central is asked only when they change).
# Usage: flatpak/generate-sources.sh   Needs: git, python3 with venv, JDK 21.
set -euo pipefail
ROOT=$(cd "$(dirname "$0")/.." && pwd)
OUT=$ROOT/flatpak/generated
TOOLS_COMMIT=9d86d336a39b9af38b86f114b6ce5820fe260f91
WORK=$(mktemp -d)
trap 'rm -rf "${WORK:?}"' EXIT
M2=${MAVEN_REPO:-$WORK/m2}
mkdir -p "$OUT"

# the manifest's Maven archive is the version of the wrapper
maven=$(sed -n 's#^distributionUrl=.*/\(apache-maven-[0-9.]*\)-bin\.zip$#\1#p' "$ROOT/backend/.mvn/wrapper/maven-wrapper.properties")
grep -q "/$maven-bin.tar.gz$" "$ROOT/flatpak/io.github.mschabhuettl.Dispofold.yml" \
  || { echo "the manifest's Maven archive is not $maven of the wrapper"; exit 1; }

git -C "$ROOT" archive HEAD backend | tar -x -C "$WORK"
# Maven Central sometimes answers 429 (too many requests): again after 60 and after 180 s, in the release run
# (FLATPAK_RELEASE=true) a fourth time after another 300 s, as a failed release costs more than the wait; the last
# try's exit code counts (Maven does not keep a 429 in the local repository, so a retry downloads again).
mvn=(-B -q -Dmaven.repo.local="$M2" package -DskipTests -Dquarkus.profile=desktop)
pauses="60 180"
if [ "${FLATPAK_RELEASE:-}" = true ]; then pauses="60 180 300"; fi
(cd "$WORK/backend" && "$ROOT/scripts/ci/retry.sh" "$pauses" ./mvnw "${mvn[@]}")
# Native libraries come in a jar per platform, chosen by the architecture of the build machine: the other
# architecture's jar is added, so that the list builds on x86_64 and aarch64
for pair in x86_64:aarch64 aarch64:x86_64; do
  have=native-linux-${pair%:*} want=native-linux-${pair#*:}
  find "$M2" -type d -path "*/$have/*" | while read -r dir; do
    other=${dir//$have/$want}
    [ -d "$other" ] && continue
    mkdir -p "$other"
    for f in "$dir"/*.jar "$dir"/*.pom; do
      name=$(basename "${f//$have/$want}")
      curl -fsSL --retry 3 --retry-delay 10 -o "$other/$name" "https://repo.maven.apache.org/maven2/${other#"$M2/"}/$name"
    done
  done
done
python3 "$ROOT/flatpak/maven-sources.py" "$M2" "$OUT/maven-sources.json"

git -C "$WORK" init -q tools
"$ROOT/scripts/ci/retry.sh" "30 60 120" git -C "$WORK/tools" fetch -q --depth 1 https://github.com/flatpak/flatpak-builder-tools.git "$TOOLS_COMMIT"
git -C "$WORK/tools" checkout -q FETCH_HEAD
python3 -m venv "$WORK/venv"
"$WORK/venv/bin/pip" install -q aiohttp==3.14.5 PyYAML==6.0.4 tomlkit==0.15.3 "$WORK/tools/node"
"$WORK/venv/bin/python" "$WORK/tools/cargo/flatpak-cargo-generator.py" "$ROOT/desktop-shell/Cargo.lock" \
  -o "$OUT/cargo-sources.json"
"$WORK/venv/bin/flatpak-node-generator" npm "$ROOT/frontend/package-lock.json" -o "$OUT/node-sources.json" \
  > /dev/null
# the browsers of playwright (the interface checks) are not part of the build
python3 - "$OUT/node-sources.json" <<'PY'
import json, sys
sources = json.load(open(sys.argv[1]))
kept = [s for s in sources if not s.get("dest", "").startswith("flatpak-node/cache/ms-playwright")]
json.dump(kept, open(sys.argv[1], "w"), indent=4)
PY
ls -l "$OUT"
sha256sum "$OUT"/*.json
