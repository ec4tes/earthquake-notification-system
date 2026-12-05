#!/usr/bin/env bash
# Alternative upload path after Docker daemon registry connection failures.
set -euo pipefail
[[ "$(uname -m)" == x86_64 ]] || { printf 'This download requires Linux x86_64.\n' >&2; exit 1; }
IMAGE_PATH=europe-west1-docker.pkg.dev/earthquake-notification-516615/earthquake-notification/earthquake-notification
IMAGE=$(docker image ls --filter "reference=${IMAGE_PATH}:initial-*" \
  --format '{{.Repository}}:{{.Tag}}' | sed -n '1p')
[[ -n "$IMAGE" ]] || { printf 'No local initial image found.\n' >&2; exit 1; }

PUSH_WORK=$(mktemp -d)
curl --fail --show-error --location --connect-timeout 15 --max-time 180 \
  https://github.com/google/go-containerregistry/releases/download/v0.22.1/go-containerregistry_Linux_x86_64.tar.gz \
  --output "$PUSH_WORK/crane.tar.gz"
printf '%s  %s\n' \
  0ab7a1d6932a213aed964ce97666c3077fe691c8606413674a8b3e0b9ec4cda0 \
  "$PUSH_WORK/crane.tar.gz" | sha256sum --check
tar -xzf "$PUSH_WORK/crane.tar.gz" -C "$PUSH_WORK" crane

docker image save "$IMAGE" --output "$PUSH_WORK/image.tar"
mkdir "$PUSH_WORK/layout"
tar -xf "$PUSH_WORK/image.tar" -C "$PUSH_WORK/layout"
PUSH_SOURCE="$PUSH_WORK/image.tar"
if [[ -f "$PUSH_WORK/layout/oci-layout" ]]; then
  # crane v0.22.1 selects the referenced image/index from the OCI layout.
  # Do not strip attestations or force a platform as a network workaround.
  PUSH_SOURCE="$PUSH_WORK/layout"
fi
"$PUSH_WORK/crane" push "$PUSH_SOURCE" "$IMAGE" --image-refs image-reference.txt
printf '\nPublished image reference:\n'
cat image-reference.txt
printf '\n'
