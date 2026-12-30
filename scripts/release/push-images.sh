#!/usr/bin/env bash
# Pushes the images of a version to a registry (after "docker login"), for both platforms under one name.
# Usage: scripts/release/push-images.sh <version> <registry/namespace> amd64|arm64|manifest|promote
#        scripts/release/push-images.sh <version> <registry/namespace> copy <source registry/namespace>
#   amd64, arm64: pushes the local images (built with that ARCH) as <version>-<arch>
#   manifest:     joins both under <version>, so that "docker pull" takes the one of its platform
#   copy:         copies <version> of both platforms from the source registry, unchanged (same digests); with
#                 DIGEST_BACKEND and DIGEST_FRONTEND exactly those images
#   promote:      points the further tags of scripts/release/image-tags.sh (<major>.<minor>, latest) at <version>;
#                 the release does this only after the pushed images passed their test. With PER_ARCH=1 also
#                 latest-amd64 and latest-arm64 (the registry that has the <version>-<arch> tags). With
#                 DIGEST_BACKEND and DIGEST_FRONTEND (sha256:...) the source is that tested image, not the tag.
#                 One tag after the other for both images, latest last, so that a failure never leaves latest
#                 of one image ahead of the other; running it again is safe.
# A single source is copied as it is (--prefer-index=false), so that every tag has the digest of its source.
set -euo pipefail
VERSION=${1:?version}
TARGET=${2:?registry}
MODE=${3:?amd64, arm64, manifest, copy or promote}
PREFIX=${IMAGE_PREFIX:-dispofold.invalid}
# every request to a registry here may be repeated: again after 30, 60 and 120 s
again() { "$(dirname "$0")/../ci/retry.sh" "30 60 120" "$@"; }
if [ "$MODE" = promote ]; then
  # the list first (a failure of image-tags.sh stops here), then without <version>
  all=$("$(dirname "$0")/image-tags.sh" "$VERSION")
  for tag in $all; do
    [ "$tag" = "$VERSION" ] && continue
    for service in backend frontend; do
      image="$TARGET/dispofold-$service"
      digest_var="DIGEST_${service^^}"
      source="$image:$VERSION"
      [ -z "${!digest_var:-}" ] || source="$image@${!digest_var}"
      again docker buildx imagetools create --prefer-index=false -t "$image:$tag" "$source"
    done
    if [ "$tag" = latest ] && [ "${PER_ARCH:-}" = 1 ]; then
      for arch in amd64 arm64; do
        for service in backend frontend; do
          image="$TARGET/dispofold-$service"
          again docker buildx imagetools create --prefer-index=false -t "$image:latest-$arch" "$image:$VERSION-$arch"
        done
      done
    fi
  done
  exit 0
fi
for service in backend frontend; do
  image="$TARGET/dispofold-$service"
  case "$MODE" in
    amd64 | arm64)
      docker tag "$PREFIX/dispofold-$service:$VERSION" "$image:$VERSION-$MODE"
      again docker push "$image:$VERSION-$MODE"
      ;;
    manifest)
      again docker buildx imagetools create -t "$image:$VERSION" "$image:$VERSION-amd64" "$image:$VERSION-arm64"
      ;;
    copy)
      digest_var="DIGEST_${service^^}"
      source="${4:?source registry}/dispofold-$service:$VERSION"
      [ -z "${!digest_var:-}" ] || source="${4}/dispofold-$service@${!digest_var}"
      again docker buildx imagetools create --prefer-index=false -t "$image:$VERSION" "$source"
      ;;
    *)
      echo "unknown mode $MODE" >&2
      exit 1
      ;;
  esac
done
