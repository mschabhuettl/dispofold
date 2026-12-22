#!/usr/bin/env bash
# Self-test of the company agreement check in scripts/check-repo.sh: the current tree passes, a planted hint in
# user-facing text fails, the generic sentences stay allowed. Also of the apt check: apt-get update in a workflow
# without scripts/ci/apt-sources.sh right before it fails. Also of the one exception to the private address
# check: allowed only as the first line of an AUR PKGBUILD. Also of the Maven sum: maven-wrapper.properties without
# distributionSha256Sum fails. Also of the highlights: highlights.json without the version of backend/pom.xml, or with
# one language of it missing or empty, fails; an entry for a later version is allowed. Runs in a temporary worktree of HEAD, so that the
# shared checkout is not touched. The planted words are assembled at run time, so that this file does not contain
# them.
set -euo pipefail
ROOT=$(git rev-parse --show-toplevel)
WORK=$(mktemp -d)
git -C "$ROOT" worktree add -q --detach "$WORK/tree" HEAD
trap 'git -C "$ROOT" worktree remove --force "$WORK/tree"; rm -rf "${WORK:?}"' EXIT
cd "$WORK/tree"

noun="Betriebs""vereinbarung"
message="Company agreement named as a source"
fail=0

if ! "$ROOT/scripts/check-repo.sh" > "$WORK/out" 2>&1; then
  echo "The current tree fails:"; cat "$WORK/out"; fail=1
fi

# file|text, one hint per case; \n is a line break, as in the wrapped guide.
planted=(
  "docs/anleitung/fragen.md|Das gilt laut $noun."
  "docs/anleitung/fragen.md|Die Werte stammen aus einer $noun für die Leitstelle."
  "docs/regeln.md|Standard nach der ""B""V."
  "docs/anleitung/einstellungen.md|Das gilt laut\n$noun der Leitstelle."
  "frontend/src/lib/texts.js|// Werte aus unserer $noun"
  "plugins/beispiel/docs/beispiel.md|Siehe $noun vom 1. März."
  "docs/anleitung/einstellungen.md|Standard 11 h ($noun)."
  "docs/anleitung/fragen.md|Das gilt laut Vereinbarung mit dem Betriebsrat."
)
for case in "${planted[@]}"; do
  file=${case%%|*}
  printf '\n%b\n' "${case#*|}" >> "$file"
  if "$ROOT/scripts/check-repo.sh" > "$WORK/out" 2>&1 || ! grep -q "$message" "$WORK/out"; then
    echo "Not caught in $file: ${case#*|}"; fail=1
  fi
  git checkout -q -- "$file"
done

# The generic sentences stay allowed.
printf '\n%s\n' "Gesetz und $noun" "Einzelheiten einer $noun." "Das entscheidet die $noun." \
  "Offene Punkte für die $noun" "" "1. Der erste Punkt." "" "## Gesetz und $noun" "" "Der Text." \
  "Grenzen aus Kollektivvertrag und $noun – mehr dazu …" >> docs/anleitung/fragen.md
if ! "$ROOT/scripts/check-repo.sh" > "$WORK/out" 2>&1; then
  echo "Generic sentences fail:"; cat "$WORK/out"; fail=1
fi
git checkout -q -- docs/anleitung/fragen.md

# A note on how the work is steered internally fails in user-facing text.
room="Control"" Room"
for text in "Diese Korrektur hat die $room gegeben." "Ohne dass der ""Eigentümer jeden Auftrag freigibt."; do
  printf '\n%s\n' "$text" >> CHANGELOG.md
  if "$ROOT/scripts/check-repo.sh" > "$WORK/out" 2>&1 \
      || ! grep -q "Internal way of working named in tracked files" "$WORK/out"; then
    echo "Not caught in CHANGELOG.md: $text"; fail=1
  fi
  git checkout -q -- CHANGELOG.md
done

# The commits' address outside the maintainer line of the AUR package fails.
address="matthias@matthiass""chabhuettl.com"
for file in docs/anleitung/fragen.md packaging/aur/dispofold-bin/PKGBUILD; do
  printf '\n# Maintainer: %s\n' "$address" >> "$file"
  if "$ROOT/scripts/check-repo.sh" > "$WORK/out" 2>&1 || ! grep -q "Private hosts or account in tracked files" "$WORK/out"; then
    echo "Not caught in $file: $address"; fail=1
  fi
  git checkout -q -- "$file"
done

# apt-get update in a workflow only right after scripts/ci/apt-sources.sh; another line in between fails too.
apt_message="apt-get update without scripts/ci/apt-sources.sh right before it"
# shellcheck disable=SC2016 # $GITHUB_WORKSPACE is written into the workflow as it is
apt_sources='"$GITHUB_WORKSPACE"/scripts/ci/apt-sources.sh'
for text in '      - run: sudo apt-get update -qq' \
    "      - run: |\n          $apt_sources\n          echo x\n          sudo apt-get  update"; do
  printf '%b\n' "$text" >> .github/workflows/flatpak-remote-check.yml
  if "$ROOT/scripts/check-repo.sh" > "$WORK/out" 2>&1 || ! grep -q "$apt_message" "$WORK/out"; then
    echo "Not caught in a workflow: $text"; fail=1
  fi
  git checkout -q -- .github/workflows/flatpak-remote-check.yml
done
printf '%s\n' '      - run: |' "          $apt_sources" '          # the lists' \
  '          sudo apt-get update -qq' >> .github/workflows/flatpak-remote-check.yml
if ! "$ROOT/scripts/check-repo.sh" > "$WORK/out" 2>&1; then
  echo "apt-get update right after the script (a comment between) fails:"; cat "$WORK/out"; fail=1
fi
git checkout -q -- .github/workflows/flatpak-remote-check.yml

# maven-wrapper.properties without the SHA-256 of the Maven of the wrapper fails
sed -i '/^distributionSha256Sum=/d' backend/.mvn/wrapper/maven-wrapper.properties
if "$ROOT/scripts/check-repo.sh" > "$WORK/out" 2>&1 || ! grep -q "no distributionSha256Sum" "$WORK/out"; then
  echo "Not caught: maven-wrapper.properties without distributionSha256Sum"; cat "$WORK/out"; fail=1
fi
git checkout -q -- backend/.mvn/wrapper/maven-wrapper.properties

# highlights.json: the version of backend/pom.xml has an entry with both languages
highlight_message="highlights.json: "
pom_version='/<artifactId>dispofold-backend<\/artifactId>/{n;s#<version>[^<]*</version>#<version>VERSION</version>#;}'
edit_entry='import json, sys; d = json.load(open("highlights.json", encoding="utf-8")); exec(sys.argv[1]); json.dump(d, open("highlights.json", "w", encoding="utf-8"))'
sed -i "${pom_version/VERSION/9.8.7}" backend/pom.xml
for change in 'pass' 'd["9.8.7"] = {"de": ["Neu"]}' 'd["9.8.7"] = {"de": ["Neu"], "en": []}' 'd["9.8.7"] = {"de": [" "], "en": ["New"]}' \
    'd["9.8.7"] = {"de": ["Neu"], "en": "New"}' 'd["9.8.7"] = {"de": ["Neu"], "en": ["New"]}; d["9.9"] = d["9.8.7"]'; do
  python3 -c "$edit_entry" "$change"
  if "$ROOT/scripts/check-repo.sh" > "$WORK/out" 2>&1 || ! grep -q "$highlight_message" "$WORK/out"; then
    echo "Not caught in highlights.json: $change"; fail=1
  fi
  git checkout -q -- highlights.json
done
python3 -c "$edit_entry" 'd["9.8.7"] = {"de": ["Neu"], "en": ["New"]}; d["9.9.0"] = d["9.8.7"]'
if ! "$ROOT/scripts/check-repo.sh" > "$WORK/out" 2>&1; then
  echo "highlights.json with the version and a later one fails:"; cat "$WORK/out"; fail=1
fi
git checkout -q -- highlights.json backend/pom.xml

if [ "$fail" -ne 0 ]; then
  echo "test-check-repo: FAILED"; exit 1
fi
echo "test-check-repo: OK"
