#!/usr/bin/env bash
# Repository hygiene checks, run in CI and before every push.
# 1. No data files (SP5 tables, backups, spreadsheets, CSV) outside tests/fixtures/synthetic/.
# 2. Synthetic fixtures say so in their file name.
# 3. No traces of code generators or steering files in history, file list or content.
# 4. No names of other hosting platforms in commit messages or files.
# 5. No mention of the old planning system in commit messages, nor in files outside its import plugin.
# 6. No organisation, region, previous project or font names.
# 7. No private domain, LAN address or account name of the owner's own hosting (only exception: the maintainer line
#    of the AUR package, which names the commits' address; self-test: test-check-repo.sh).
# 8. No company agreement named as the source of a value in user-facing text (self-test: test-check-repo.sh).
# 9. Every apt-get update in .github/ comes right after scripts/ci/apt-sources.sh, which first removes the package
#    sources of the runner image outside the Ubuntu archive (issue #69; self-test: test-check-repo.sh).
# 10. The Maven of the wrapper has its SHA-256 in maven-wrapper.properties, which scripts/fetch-maven.sh checks the
#    archive against on every run (self-test: test-check-repo.sh).
# 11. highlights.json (what the program shows after an update) has an entry in German and English for the version in
#    backend/pom.xml; entries for later versions are allowed (self-test: test-check-repo.sh).
# 12. Every workflow file under .github/workflows/ is valid YAML (a name with an unquoted ": " made release.yml invalid
#    once, and the line-based checks of scripts/release/ did not see it).
# The search patterns use character classes so that this file does not match itself.
set -euo pipefail
export LC_ALL=C.UTF-8
cd "$(git rev-parse --show-toplevel)"
# File names with umlauts come out unquoted, so that the extension checks below see them (for this process only).
export GIT_CONFIG_COUNT=1 GIT_CONFIG_KEY_0=core.quotePath GIT_CONFIG_VALUE_0=false
fail=0

data_files=$(git ls-files | grep -i -E '\.(dbf|cdx|fpt|bak|zip|7z|xlsx?|xlsm|csv|ods)$' \
  | grep -v '^tests/fixtures/synthetic/' || true)
if [ -n "$data_files" ]; then
  echo "Data files outside tests/fixtures/synthetic/:"; echo "$data_files"; fail=1
fi

# The file name itself must say so (the folder name does not count).
unmarked=$(git ls-files tests/fixtures/synthetic/ | grep -v -i -E '/[^/]*synthetic[^/]*$' || true)
if [ -n "$unmarked" ]; then
  echo "Fixtures without 'synthetic' in the file name:"; echo "$unmarked"; fail=1
fi

words='[c]laude|[a]nthropic|[c]o-authored|[g]enerated with|\b[a]i\b|[l]lm|[c]odex'
if git log --format='%an %ae %cn %ce%n%B' | grep -i -E "$words"; then
  echo "Forbidden words in commit metadata"; fail=1
fi
if git ls-files | grep -i -E '[b]rief|[c]laude|[a]gents\.md|\.[c]laude'; then
  echo "Steering files are tracked"; fail=1
fi
# How the work is steered internally is no information for users: no name of the steering session and no note that
# corrections come without the owner's single approval, in tracked files or in commit messages. "Leitstelle" is
# the users' own term (dispatch centre) and stays allowed.
internal='[c]ontrol[ -]?[r]oom|[k]ontrollraum|[S]teuerung \([C]ontrol|hat die [S]teuerung|ohne dass der [E]igentümer|[e]inzeln freigibt'
if git log --format='%B' | grep -i -E "$internal"; then
  echo "Internal way of working named in commit messages"; fail=1
fi
if git grep -I -n -i -E "$internal" -- . ':!scripts/check-repo.sh'; then
  echo "Internal way of working named in tracked files"; fail=1
fi
# The first list is searched in binary files too (e.g. metadata in images). The others only in text files, where
# a match cannot be chance bytes; the two-letter word only in capitals, since the solver's Java package starts
# with its lower-case form. The Tauri configuration's key for the WebView2 install mode holds the three letters by
# chance: that one file is searched without it.
if git grep -i -n -E '[c]laude|[a]nthropic|[c]hatgpt|[o]penai|[l]lm' -- . ':!desktop-shell/tauri.conf.json' \
  || sed 's/"webviewInsta[l]lMode"://' desktop-shell/tauri.conf.json | grep -i -n -E '[c]laude|[a]nthropic|[c]hatgpt|[o]penai|[l]lm' \
  || git grep -I -i -n -E '[c]odex|[c]o-authored|[g]enerated with' || git grep -I -n -E '\b[A]I\b'; then
  echo "Forbidden words in tracked files"; fail=1
fi

# A shift is not judged: the flag is called "Fair verteilen" (the field keeps its English name), never the old word.
if git grep -I -n -i -E '[u]nbeliebt'; then
  echo "Old word for fairly distributed shifts in tracked files"; fail=1
fi

# The core knows only its own data format; the old planning system appears only in the plugin that imports from it
# (plugins/[s]p5/: its code, texts and help pages). Elsewhere only these technical tokens may name it: paths into the
# plugin's folder and its package, its help page ids, and the repository of the Python program it is compared with.
# (This file names data file types above on purpose and is therefore not searched.)
legacy='\b[s]p5|[s]chichtplaner|\b[d]bf\b'
tokens='plugins[/.][s]p5\b[^[:space:])`"'"'"'#]*|plugin-[s]p5-[a-z0-9-]*|\b[s]p5-export\b'
if git log --format='%B' | grep -n -i -E "$legacy"; then
  echo "Old planning system named in commit messages"; fail=1
fi
if git grep -n -i -E "$legacy" -- . ':!scripts/check-repo.sh' ':(exclude,glob)plugins/[s]p5/**' \
    | sed -E "s#$tokens##g" | grep -i -E "$legacy"; then
  echo "Old planning system named in tracked files outside its plugin"; fail=1
fi

# Neutral product: no organisation, region or previous project name, no previous fonts.
names='[s]hiftfold|[a]t\.[r]ls|[S]teiermark|[R]ote[sn]? [K]reuz|[R]ed [C]ross|[Ö]RK|[r]oteskreuz|[r]ls-|[S]ource Sans|[s]ource-sans|[D]unant'
abbrev='\b[R]LS\b'
if git log --format='%B' | grep -n -i -E "$names" || git log --format='%B' | grep -n -E "$abbrev"; then
  echo "Old names in commit messages"; fail=1
fi
if git grep -n -i -E "$names" || git grep -n -E "$abbrev"; then
  echo "Old names in tracked files"; fail=1
fi

# The demo world is invented: no area ids, shift codes or area names of a real dispatch centre.
# Whole words and case sensitive, so that ordinary words do not match; binary files are left to check-images.sh.
codes='\b([N]CT|[K]CTS?|[A]END|[N]EM|[O]vD|[O]VD|[D]P|[N]-CT|[K]-CT)\b|(^|[^[:alnum:]])[Ä]ND\b'
areas='[N]otruf Calltaking|[K]rankentransport Calltaking|[O]ffizier vom Dienst|[Ä]rztenotdienst|[N]otarzt-Einsatzmittel'
if git log --format='%B' | grep -n -E "$codes|$areas"; then
  echo "Real codes or area names in commit messages"; fail=1
fi
if git grep -I -n -E "$codes|$areas"; then
  echo "Real codes or area names in tracked files"; fail=1
fi

# Default values are "Standardwert, einstellbar": user-facing text never names a company agreement as their source.
# Generic text stays allowed ("Gesetz und Betriebsvereinbarung", "entscheidet die Betriebsvereinbarung",
# "Einzelheiten einer Betriebsvereinbarung"); a hint is the abbreviation, a source word or possessive before the noun
# ("laut", "gemäß", "nach", "unsere"; with "laut", "gemäß" and "unsere" also a plain "Vereinbarung"), the noun in
# brackets or after "Quelle", or a name, date or subject after it ("für", "der", "vom", a number, a quote).
# Lines are joined within a paragraph first, since the guide wraps its text (\h then never crosses a paragraph);
# perl reads bytes, hence „ as a group and not in a character class.
agreement='[*_]*(?i:[b]etriebs|[d]ienst)vereinbarung(?:en|s)?\b[*_]*'
article='(?:(?i:der|die|einer|unserer|dieser)\h+)?'
hint="\\b(?i:laut|lt\\.|gem(?:äß|\\.)|nach|entsprechend|siehe|unser\\w*|hiesige\\w*|aus (?:der|einer|unserer))\\h+$article$agreement"
hint="$hint|\\b(?i:laut|gem(?:äß|\\.)|unser\\w*)\\h+$article[*_]*[V]ereinbarung"
hint="$hint|\\(\\h*$agreement\\h*\\)|\\b(?i:quelle):?\\h+$article$agreement"
hint="$hint|$agreement\\h+(?:(?:für|über|vom|von|der|des|zur|zum|Nr\\.?)\\b|[0-9\"']|„)|\\b[B]Vs?\\b"
if git grep -z -l -I -i -E '[v]ereinbarung|\b[b]vs?\b' -- '*.md' mkdocs.yml tools/docs frontend/src plugins \
    backend/src/main/resources | HINT="$hint" xargs -0 -r perl -0777 -ne \
    'BEGIN { $re = qr/$ENV{HINT}/ } s/[ \t]*\n(?![ \t]*\n)[ \t]*/ /g; print "$ARGV: $1\n" while /($re)/g' | grep .; then
  echo "Company agreement named as a source in user-facing text"; fail=1
fi

# The owner's own hosting stays out of the repository. The public account name (as in ghcr.io/<account>) is
# allowed; any other form of the name, such as the private domain, and LAN addresses are not.
private='(^|[^m])[s]chabhuettl|\b192\.168\.[0-9]'
if git log --format='%B' | grep -n -i -E "$private"; then
  echo "Private hosts or account in commit messages"; fail=1
fi
# Only exception: the maintainer line of the AUR package names the address of the repository's commits.
maintainer='^packaging/aur/[^/:]+/PKGBUILD:1:# Maintainer: Matthias Schabhüttl <matthias@matthias[s]chabhuettl\.com>$'
if git grep -I -n -i -E "$private" | grep -v -E "$maintainer"; then
  echo "Private hosts or account in tracked files"; fail=1
fi

# the line before each apt-get update (comments and blank lines skipped) runs scripts/ci/apt-sources.sh
# shellcheck disable=SC2016 # the variables are awk's
apt=$(git ls-files -z -- '.github/*.yml' '.github/*.yaml' | xargs -0 -r awk '
  FNR == 1 { prev = "" }
  /^[[:space:]]*#/ { next }
  /apt-get +update/ && prev !~ /scripts\/ci\/apt-sources\.sh/ { print FILENAME ":" FNR ": " $0 }
  NF { prev = $0 }')
if [ -n "$apt" ]; then
  echo "$apt"; echo "apt-get update without scripts/ci/apt-sources.sh right before it"; fail=1
fi

if ! grep -Eq '^distributionSha256Sum=[0-9a-f]{64}$' backend/.mvn/wrapper/maven-wrapper.properties; then
  echo "backend/.mvn/wrapper/maven-wrapper.properties: no distributionSha256Sum of 64 hex digits"; fail=1
fi

if ! python3 - <<'PY'
import json, re, sys
pom = open("backend/pom.xml", encoding="utf-8").read()
version = re.search(r"<artifactId>dispofold-backend</artifactId>\s*<version>([^<]*)</version>", pom).group(1)
try:
    entries = json.load(open("highlights.json", encoding="utf-8"))
except (OSError, ValueError) as e:
    sys.exit(f"highlights.json: {e}")
problems = [] if version in entries else [f"no entry for {version}, the version in backend/pom.xml"]
for name, entry in entries.items():
    if not re.match(r"(0|[1-9]\d*)(\.(0|[1-9]\d*)){2}\Z", name):
        problems.append(f"{name} is no version x.y.z")
    for language in ("de", "en"):
        points = entry.get(language)
        if not isinstance(points, list) or not points or not all(isinstance(p, str) and p.strip() for p in points):
            problems.append(f"{name} has no list of texts for {language}")
for problem in problems:
    print(f"highlights.json: {problem}")
sys.exit(bool(problems))
PY
then
  echo "highlights.json without the short points of this version in German and English"; fail=1
fi

# a workflow that is not valid YAML does not run at all (the line-based checks of scripts/release/ do not see it)
if ! python3 - <<'PY'
import glob, sys
try:
    import yaml
except ImportError:
    print("PyYAML is not installed: the workflow files are not parsed")
    sys.exit(0)
bad = False
for f in sorted(glob.glob(".github/workflows/*.yml")):
    try:
        yaml.safe_load(open(f, encoding="utf-8"))
    except yaml.YAMLError as e:
        print(f"{f}: {str(e).splitlines()[0]} {getattr(e, 'problem_mark', '')}")
        bad = True
sys.exit(bad)
PY
then
  echo "a workflow file is not valid YAML"; fail=1
fi

if [ "$fail" -ne 0 ]; then
  echo "check-repo: FAILED"; exit 1
fi
echo "check-repo: OK"
