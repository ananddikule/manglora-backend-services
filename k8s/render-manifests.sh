#!/usr/bin/env bash
set -euo pipefail
source "$(dirname "$0")/environment.sh"
require_image
[[ -f "$MANIFEST_DIR/kustomization.yaml" ]] || { echo "Missing manifests in $MANIFEST_DIR" >&2; exit 1; }
# Keep the source checkout and its image placeholders unchanged.
tmp="$(mktemp -d)"
trap 'rm -rf "$tmp"' EXIT
cp "$MANIFEST_DIR"/*.yaml "$MANIFEST_DIR/config.env" "$tmp/"
if [[ "$SERVICE_NAME" == manglora-service ]]; then
  case "${MANGLORA_OTP_TEST_MODE:-false}" in
    true|false) printf '\nMANGLORA_OTP_TEST_MODE=%s\n' "${MANGLORA_OTP_TEST_MODE:-false}" >> "$tmp/config.env" ;;
    *) echo 'MANGLORA_OTP_TEST_MODE must be true or false' >&2; exit 2 ;;
  esac
fi
cat >> "$tmp/kustomization.yaml" <<YAML
images:
  - name: $SERVICE_NAME
    newName: "${IMAGE%:*}"
    newTag: "${IMAGE##*:}"
YAML
# Keep the initial deployment internal until the bootstrap owner is secured.
case "${INTERNAL_ONLY:-true}" in
  true) ;;
  false)
    if [[ "$SERVICE_NAME" == manglora-service ]]; then
      printf '%s\n' 'patches:' '  - path: nodeport.yaml' >> "$tmp/kustomization.yaml"
    fi ;;
  *) echo 'INTERNAL_ONLY must be true or false' >&2; exit 2 ;;
esac
kubectl kustomize "$tmp" > "$tmp/rendered"
grep -Fq "image: $IMAGE" "$tmp/rendered" || { echo "Failed to set deployment image" >&2; exit 1; }
cat "$tmp/rendered"
