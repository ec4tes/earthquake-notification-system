#!/usr/bin/env bash
# Run from the extracted build bundle directory in Google Cloud Shell.
set -euo pipefail
PROJECT_ID=earthquake-notification-516615
REGISTRY=europe-west1-docker.pkg.dev
IMAGE_PATH="$REGISTRY/$PROJECT_ID/earthquake-notification/earthquake-notification"
IMAGE_TAG="initial-$(date -u +%Y%m%d-%H%M%S)"
IMAGE="$IMAGE_PATH:$IMAGE_TAG"

test -f Dockerfile || { printf 'Run this script from the build bundle directory.\n' >&2; exit 1; }
sha256sum --check BUILD_MANIFEST.sha256
gcloud artifacts repositories describe earthquake-notification \
  --project="$PROJECT_ID" --location=europe-west1 --format='value(name)'
gcloud auth configure-docker "$REGISTRY" --quiet
DOCKER_BUILDKIT=1 docker build --platform linux/amd64 --tag "$IMAGE" .
docker push "$IMAGE"

IMAGE_REF=$(docker image inspect "$IMAGE" --format '{{index .RepoDigests 0}}')
[[ "$IMAGE_REF" == "$IMAGE_PATH@sha256:"* ]] || {
  printf 'Expected registry digest was not found; check push output.\n' >&2
  exit 1
}
printf '%s\n' "$IMAGE_REF" > image-reference.txt
printf '\nPublished image (use this digest for deployment):\n%s\n' "$IMAGE_REF"
