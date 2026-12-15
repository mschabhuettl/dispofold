#!/usr/bin/env bash
# The licences of the Ubuntu packages whose libraries the AppImage bundles (THIRD_PARTY.md): every library under
# usr/lib of the AppImage (not the program folder usr/lib/Dispofold) is mapped to the package that owns it on this
# system (dpkg -S, under /usr/lib and /lib, since a merged /usr lists some only under /lib).
#   config <AppImage> <out-dir>  writes <out-dir>/PACKAGES.txt (package and version, dpkg-query -W) and
#                                <out-dir>/tauri.json, which puts it and the copyright file of each package
#                                (/usr/share/doc/<package>/copyright) into the next build of the AppImage; fails
#                                when a library has no package or a package no copyright file
#   check <AppImage>             fails unless the AppImage holds both for each package of its libraries
# Usage: scripts/desktop/appimage-licences.sh config <AppImage> <out-dir> | check <AppImage>
# Needs: dpkg, python3. Runs on the system the AppImage was built on.
set -euo pipefail
MODE=${1:?config or check}
IMG=$(realpath "${2:?AppImage}")
WORK=$(mktemp -d)
trap 'rm -rf "${WORK:?}"' EXIT
TRIPLET=$(uname -m)-linux-gnu
fail() { echo "AppImage licences: $*" >&2; exit 1; }

(cd "$WORK" && "$IMG" --appimage-extract > /dev/null)
ROOT=$WORK/squashfs-root

# owner <path under usr/lib of the AppImage>: the package (with its architecture) that installed the library
owner() {
  local rel=${1#usr/lib/} name candidates path
  name=$(basename "$1")
  if [ "$rel" = "$name" ]; then # linuxdeploy puts libraries flat into usr/lib
    candidates="/usr/lib/$TRIPLET/$name /lib/$TRIPLET/$name /usr/lib/$name /lib/$name"
  else # plugins keep their folders, some without the architecture's folder (gdk-pixbuf loaders)
    candidates="/usr/lib/$rel /lib/$rel /usr/lib/$TRIPLET/$rel /lib/$TRIPLET/$rel"
  fi
  for path in $candidates; do
    dpkg -S "$path" 2> /dev/null |
      awk -F': ' -v p="$path" '$1 !~ /^diversion/ && $2 == p {print $1; found = 1} END {exit !found}' && return 0
  done
  # else by the file name alone, if exactly one package has a file of that name
  dpkg -S "*/$name" 2> /dev/null |
    awk -F': ' -v n="/$name" '$1 !~ /^diversion/ && substr($2, length($2) - length(n) + 1) == n {print $1}' |
    sort -u | awk '{p[NR] = $0} END {if (NR == 1) print p[1]; exit NR != 1}'
}

declare -A packages=()
while IFS= read -r lib; do
  # a copy of a library of the bundled Java runtime (linuxdeploy follows its dependencies): its licence is the
  # runtime's (usr/lib/Dispofold/runtime/legal), only an identical copy counts
  copy=$(cd "$ROOT" && find usr/lib/Dispofold/runtime -type f -name "${lib##*/}" -print -quit)
  if [ -n "$copy" ] && cmp -s "$ROOT/$copy" "$ROOT/$lib"; then continue; fi
  pkg=$(owner "$lib") || fail "no single package owns $lib (looked under /usr/lib and /lib, then by its name)"
  for p in ${pkg//,/ }; do packages[$p]=$lib; done
done < <(cd "$ROOT" && find usr/lib -path usr/lib/Dispofold -prune -o -type f -name '*.so*' -print | sort)
[ "${#packages[@]}" -gt 0 ] || fail "no library in usr/lib"

case "$MODE" in
  config)
    OUT=$(mkdir -p "${3:?out dir}" && realpath "$3")
    dpkg-query -W -f '${binary:Package} ${Version}\n' "${!packages[@]}" | sort > "$OUT/PACKAGES.txt"
    files=("/usr/share/doc/PACKAGES.txt" "$OUT/PACKAGES.txt")
    for p in "${!packages[@]}"; do
      copyright=$(realpath -e "/usr/share/doc/${p%%:*}/copyright" 2> /dev/null) ||
        fail "package ${p%%:*} (of ${packages[$p]}) has no copyright file"
      files+=("/usr/share/doc/${p%%:*}/copyright" "$copyright")
    done
    python3 -I -c 'import json, sys; a = sys.argv[1:]
print(json.dumps({"bundle": {"linux": {"appimage": {"files": dict(zip(a[::2], a[1::2]))}}}}, indent=1))' \
      "${files[@]}" > "$OUT/tauri.json"
    echo "AppImage licences: ${#packages[@]} packages, their copyright files and versions into the AppImage"
    ;;
  check)
    for p in "${!packages[@]}"; do
      [ -f "$ROOT/usr/share/doc/${p%%:*}/copyright" ] ||
        fail "no usr/share/doc/${p%%:*}/copyright in the AppImage (package of ${packages[$p]})"
      grep -q "^$p " "$ROOT/usr/share/doc/PACKAGES.txt" 2> /dev/null ||
        fail "$p is not in usr/share/doc/PACKAGES.txt of the AppImage"
    done
    echo "AppImage licences: copyright file and version of each of the ${#packages[@]} packages in the AppImage"
    ;;
  *) fail "unknown mode $MODE" ;;
esac
