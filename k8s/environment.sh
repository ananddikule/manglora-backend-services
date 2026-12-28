#!/usr/bin/env bash
# Sourced by the release scripts. The notification project is a separate checkout.
K8S_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
API_DIR="$(dirname "$K8S_DIR")"
[[ "${DEPLOY_ENVIRONMENT:-dev}" == dev ]] || { echo "Only the dev deployment is defined." >&2; exit 2; }
case "${MANGLORA_COMPONENT:-api}" in
  api) SERVICE_NAME=manglora-service; PROJECT_DIR="$API_DIR" ;;
  notification)
    SERVICE_NAME=manglora-notification
    PROJECT_DIR="${NOTIFICATION_DIR:-$API_DIR/../manglora_ai_notificationservice}" ;;
  *) echo "MANGLORA_COMPONENT must be api or notification" >&2; exit 2 ;;
esac
MANIFEST_DIR="$PROJECT_DIR/k8s/dev"
K8S_NAMESPACE="${K8S_NAMESPACE:-default}"
ROLLOUT_TIMEOUT="${ROLLOUT_TIMEOUT:-900s}"
PROFILE=dev,kubernetes
HEALTH_PATH=/manglora-service/health/check

require_image() {
  # A unique tag makes each build a new revision, even when the configuration is unchanged.
  [[ "${IMAGE:-}" =~ ^[a-z0-9][a-z0-9./:_-]*/[a-z0-9][a-z0-9._-]*:[A-Za-z0-9_][A-Za-z0-9_.-]{0,127}$ &&
     "$IMAGE" != *:latest && "$IMAGE" != *:bootstrap ]] || {
    echo "Set IMAGE to a repository with an explicit build tag, e.g. docker.io/ananddikule/$SERVICE_NAME:42-f37a1bf" >&2
    exit 2
  }
}
