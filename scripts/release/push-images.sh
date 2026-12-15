#!/usr/bin/env bash
# Pushes the images of a version to a registry (after "docker login"), for both platforms under one name.
# Usage: scripts/release/push-images.sh <version> <registry/namespace> amd64|arm64|manifest|promote
#        scripts/release/push-images.sh <version> <registry/namespace> copy <source registry/namespace>
#   amd64, arm64: pushes the local images (built with that ARCH) as <version>-<arch>
#   manifest:     joins both under <version>, so that "docker pull" takes the one of its platform
#   copy:         copies <version> of both platforms from the source registry, unchanged (same digests)
#   promote:      points the further tags of scripts/release/image-tags.sh (<major>.<minor>, latest) at <version>;
#                 the release does this only after the pushed images passed their test. With PER_ARCH=1 also
#                 latest-amd64 and latest-arm64 (the registry that has the <version>-<arch> tags).
# A single source is copied as it is (--prefer-index=false), so that every tag has the digest of its source.
set -euo pipefail
VERSION=${1:?version}
TARGET=${2:?registry}
MODE=${3:?amd64, arm64, manifest, copy or promote}
PREFIX=${IMAGE_PREFIX:-dispofold.invalid}
if [ "$MODE" = promote ]; then
  mapfile -t TAGS < <("$(dirname "$0")/image-tags.sh" "$VERSION" | grep -vxF "$VERSION" || true)
fi
for service in backend frontend; do
  image="$TARGET/dispofold-$service"
  case "$MODE" in
    amd64 | arm64)
      docker tag "$PREFIX/dispofold-$service:$VERSION" "$image:$VERSION-$MODE"
      docker push "$image:$VERSION-$MODE"
      ;;
    manifest)
      docker buildx imagetools create -t "$image:$VERSION" "$image:$VERSION-amd64" "$image:$VERSION-arm64"
      ;;
    copy)
      docker buildx imagetools create --prefer-index=false -t "$image:$VERSION" "${4:?source registry}/dispofold-$service:$VERSION"
      ;;
    promote)
      for tag in "${TAGS[@]}"; do
        docker buildx imagetools create --prefer-index=false -t "$image:$tag" "$image:$VERSION"
        if [ "$tag" = latest ] && [ "${PER_ARCH:-}" = 1 ]; then
          for arch in amd64 arm64; do
            docker buildx imagetools create --prefer-index=false -t "$image:latest-$arch" "$image:$VERSION-$arch"
          done
        fi
      done
      ;;
    *)
      echo "unknown mode $MODE" >&2
      exit 1
      ;;
  esac
done
