#!/usr/bin/env bash
# Runs a command with the signing key of the package sources (docs/release.md, "Paketquellen"): imports the secret
# PACKAGES_GPG_KEY into a throwaway GnuPG home and passes to the command:
#   GPG_KEY_ID   the first key of packaging/repo/dispofold-packages.asc that the secret holds: it signs the rpm
#                files and repomd.xml (one signature only)
#   GPG_KEY_IDS  every key of the file that the secret holds: all of them sign the apt lists (InRelease,
#                Release.gpg), so that during a change of key both old and new clients accept them
#   GPG_HOMEDIR, PUBLIC_KEY (the file)
# The home is removed afterwards.
# Usage: PACKAGES_GPG_KEY=... scripts/release/with-package-key.sh <command> [args...]
set -euo pipefail
# a fixed PATH and no environment hooks: nothing an earlier step set (GITHUB_PATH, BASH_ENV, LD_PRELOAD) runs with the
# key (the tools of package-repo come from the distribution, under /usr/bin)
export PATH=/usr/sbin:/usr/bin:/sbin:/bin
unset BASH_ENV ENV CDPATH LD_PRELOAD LD_LIBRARY_PATH LD_AUDIT
: "${PACKAGES_GPG_KEY:?the secret PACKAGES_GPG_KEY is missing (packaging/repo/dispofold-packages.asc is there)}"
# out of the environment before the first program starts (gpg-agent and every later process would inherit it);
# printf is a builtin, so no child gets the key except gpg on its input. The environment this script was started
# with (/proc/<pid>/environ) keeps it while the script runs, as for any process given a secret that way. Errors
# of the import are shown (no key material).
key=$PACKAGES_GPG_KEY
unset PACKAGES_GPG_KEY
PUBLIC_KEY=$(cd "$(dirname "$0")/../.." && pwd)/packaging/repo/dispofold-packages.asc
GPG_HOMEDIR=$(mktemp -d)
trap 'gpgconf --homedir "$GPG_HOMEDIR" --kill all; rm -rf "${GPG_HOMEDIR:?}"' EXIT
printf '%s\n' "$key" | gpg --homedir "$GPG_HOMEDIR" --batch --quiet --import
unset key
GPG_KEY_IDS=
# primary keys of the file, in its order (a "fpr" line right after a "pub" line)
keys=$(gpg --show-keys --with-colons "$PUBLIC_KEY")
mapfile -t primaries < <(awk -F: '$1 == "pub" {p = 1; next} p && $1 == "fpr" {print $10; p = 0}' <<<"$keys")
for fpr in "${primaries[@]}"; do
  if gpg --homedir "$GPG_HOMEDIR" --list-secret-keys "$fpr" > /dev/null 2>&1; then GPG_KEY_IDS+="$fpr "; fi
done
GPG_KEY_IDS=${GPG_KEY_IDS% }
[ -n "$GPG_KEY_IDS" ] || { echo "the secret PACKAGES_GPG_KEY holds none of the keys of packaging/repo/dispofold-packages.asc" >&2; exit 1; }
GPG_KEY_ID=${GPG_KEY_IDS%% *}
echo "package key: $GPG_KEY_ID (apt lists: $GPG_KEY_IDS)"
export GPG_HOMEDIR GPG_KEY_ID GPG_KEY_IDS PUBLIC_KEY
"$@"
