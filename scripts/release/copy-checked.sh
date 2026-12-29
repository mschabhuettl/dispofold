#!/usr/bin/env bash
# Copies the files of a folder into another only if they are the ones a job made: the SHA-256 over the SHA-256 of all
# files (not hidden, in the order of LC_ALL=C sort) must be the expected one, and then exactly the files that were
# counted are copied (a hidden file or a link in the folder is not counted and so not copied).
# Usage: scripts/release/copy-checked.sh <folder> <expected sha256> <target folder>   (the release's pages job; test: test-unpack-and-copy.sh)
set -euo pipefail
src=${1:?folder}
expected=${2:?expected sha256}
dest=${3:?target folder}
sums=$(cd "$src" && find . -type f -not -path '*/.*' -print0 | LC_ALL=C sort -z | xargs -0 sha256sum | sha256sum | cut -d' ' -f1)
[ "$sums" = "$expected" ] || { echo "$src is not what the job made"; exit 1; }
mkdir -p "$dest"
dest=$(cd "$dest" && pwd)
(cd "$src" && find . -type f -not -path '*/.*' -print0 | xargs -0 --no-run-if-empty cp --parents -t "$dest")
