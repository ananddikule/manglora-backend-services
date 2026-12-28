#!/usr/bin/env bash
set -euo pipefail
source "$(dirname "$0")/environment.sh"
require_image
# The worker compiles against the API's shared entities without copying local project settings.
args=(build --pull)
if [[ "$SERVICE_NAME" == manglora-notification ]]; then
  args+=(--build-context "shared=$API_DIR/shared-entities")
fi
if [[ -n "${TARGET_PLATFORM:-}" ]]; then args+=(--platform "$TARGET_PLATFORM"); fi
docker "${args[@]}" -t "$IMAGE" "$PROJECT_DIR"
