#!/usr/bin/env bash
# Signs the lists of the package sources (docs/release.md, "Paketquellen"): InRelease and Release.gpg of an apt
# directory (by every key of GPG_KEY_IDS, during a change of key both), repomd.xml.asc of an rpm directory (by
# GPG_KEY_ID). Only gpg runs here: the release builds the lists without the key and calls this through
# scripts/release/with-package-key.sh.
# Usage: scripts/release/sign-sources.sh <apt-dir|-> <rpm-dir|->
# Environment: GPG_HOMEDIR, GPG_KEY_ID, GPG_KEY_IDS (optional).
set -euo pipefail
APT=${1:?apt dir or -}
RPM=${2:?rpm dir or -}
: "${GPG_HOMEDIR:?}" "${GPG_KEY_ID:?}"
sign=(gpg --homedir "$GPG_HOMEDIR" --batch --yes --quiet --digest-algo SHA512)
if [ "$APT" != - ]; then
  apt=("${sign[@]}")
  for key in ${GPG_KEY_IDS:-$GPG_KEY_ID}; do apt+=(--local-user "$key"); done
  "${apt[@]}" --clearsign -o "$APT/InRelease" "$APT/Release"
  "${apt[@]}" --armor --detach-sign -o "$APT/Release.gpg" "$APT/Release"
fi
if [ "$RPM" != - ]; then
  "${sign[@]}" --local-user "$GPG_KEY_ID" --armor --detach-sign -o "$RPM/repodata/repomd.xml.asc" "$RPM/repodata/repomd.xml"
fi
