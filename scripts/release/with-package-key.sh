#!/usr/bin/env bash
# Runs a command with the signing key of the package sources (docs/release.md, "Paketquellen"): imports the secret
# PACKAGES_GPG_KEY into a throwaway GnuPG home, checks that it is the key of packaging/repo/dispofold-packages.asc,
# and passes GPG_HOMEDIR, GPG_KEY_ID and PUBLIC_KEY to the command. The home is removed afterwards.
# Usage: PACKAGES_GPG_KEY=... scripts/release/with-package-key.sh <command> [args...]
set -euo pipefail
: "${PACKAGES_GPG_KEY:?the secret PACKAGES_GPG_KEY is missing (packaging/repo/dispofold-packages.asc is there)}"
PUBLIC_KEY=$(cd "$(dirname "$0")/../.." && pwd)/packaging/repo/dispofold-packages.asc
GPG_HOMEDIR=$(mktemp -d)
trap 'gpgconf --homedir "$GPG_HOMEDIR" --kill all; rm -rf "${GPG_HOMEDIR:?}"' EXIT
printf '%s\n' "$PACKAGES_GPG_KEY" | gpg --homedir "$GPG_HOMEDIR" --batch --quiet --import 2> /dev/null
unset PACKAGES_GPG_KEY
GPG_KEY_ID=$(gpg --show-keys --with-colons "$PUBLIC_KEY" | awk -F: '/^fpr/ && !f {f = $10} END {print f}')
gpg --homedir "$GPG_HOMEDIR" --list-secret-keys "$GPG_KEY_ID" > /dev/null 2>&1 \
  || { echo "the secret PACKAGES_GPG_KEY is not the key of packaging/repo/dispofold-packages.asc" >&2; exit 1; }
export GPG_HOMEDIR GPG_KEY_ID PUBLIC_KEY
"$@"
