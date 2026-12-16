#!/usr/bin/env bash
# Prints the Snap Store channel a release goes to: the given channel (vars.SNAP_PUBLISH, edge or candidate) when the
# version is the newest release (image-tags.sh names latest), nothing otherwise. snapd moves everybody on the channel
# to what is released there, and a patch of an older minor would meet data of a newer version, which the launcher
# refuses (desktop.version.dataNewerPackage; up to 0.57.0 desktop.version.dataNewer). Any other channel, stable
# included, is an error.
# Usage: scripts/release/snap-channel.sh <version> <channel>
set -euo pipefail
VERSION=${1:?version}
CHANNEL=${2:?channel}
case "$CHANNEL" in
  edge|candidate) ;;
  *) echo "Snap Store channel '$CHANNEL': only edge or candidate" >&2; exit 1 ;;
esac
tags=$("$(dirname "$0")/image-tags.sh" "$VERSION")
if grep -qx latest <<<"$tags"; then
  echo "$CHANNEL"
else
  echo "$VERSION is not the newest release: not to the Snap Store channel $CHANNEL" >&2
fi
