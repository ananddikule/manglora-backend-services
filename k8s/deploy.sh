#!/usr/bin/env bash
set -euo pipefail
source "$(dirname "$0")/environment.sh"
case "${1:-}" in
  render) exec bash "$K8S_DIR/render-manifests.sh" ;;
  check|deploy) require_image ;;
  verify|rollback) ;;
  *) echo "Usage: bash k8s/deploy.sh render|check|deploy|verify|rollback" >&2; exit 2 ;;
esac
: "${KUBE_CONTEXT:?Select the Janmeter dev cluster explicitly with KUBE_CONTEXT}"
kube() { kubectl --context="$KUBE_CONTEXT" --namespace="$K8S_NAMESPACE" "$@"; }
echo "Target context=$KUBE_CONTEXT namespace=$K8S_NAMESPACE service=$SERVICE_NAME" >&2
target="deployment/$SERVICE_NAME"
scratch="$(mktemp -d)"
forward_pid=
cleanup() {
  if [[ -n "$forward_pid" ]]; then
    kill "$forward_pid" 2>/dev/null || true
    wait "$forward_pid" 2>/dev/null || true
  fi
  rm -rf "$scratch"
}
trap cleanup EXIT

check_keys() {
  local secret="$1" names key
  shift
  # Fetch only names of nonempty keys in the output, without writing credentials to disk or logs.
  names="$(kube get secret "$secret" -o 'go-template={{range $k,$v := .data}}{{if $v}}{{$k}}{{"\n"}}{{end}}{{end}}')"
  for key in "$@"; do
    grep -Fxq "$key" <<<"$names" || { echo "Missing $key in $secret" >&2; exit 1; }
  done
}

preflight() {
  bash "$K8S_DIR/render-manifests.sh" > "$scratch/rendered.yaml"
  check_keys dockerhub-registry .dockerconfigjson
  check_keys manglora-secrets MANGLORA_DB_URL MANGLORA_DB_USER MANGLORA_DB_PASSWORD MANGLORA_OTP_KEY MANGLORA_JWT_SECRET
  kube auth can-i watch deployments.apps --quiet
  if [[ "$SERVICE_NAME" == manglora-notification ]]; then
    check_keys manglora-notification-secrets META_WHATSAPP_TOKEN META_WHATSAPP_GRAPH_VERSION META_WHATSAPP_PHONE_NUMBER_ID META_WHATSAPP_OTP_TEMPLATE
    if grep -qx 'MANGLORA_OTP_EMAIL_ENABLED=true' "$K8S_DIR/dev/config.env"; then
      check_keys manglora-notification-secrets MANGLORA_SMTP_HOST MANGLORA_SMTP_USERNAME MANGLORA_SMTP_PASSWORD
    fi
    # The API owns Liquibase. Wait until that service has migrated and started.
    kube rollout status deployment/manglora-service --timeout="$ROLLOUT_TIMEOUT"
  else
    kube auth can-i create pods --subresource=portforward --quiet
  fi
  kube apply --dry-run=server -f "$scratch/rendered.yaml"
}

current_image() {
  kube get "$target" --ignore-not-found -o 'jsonpath={.spec.template.spec.containers[0].image}'
}

verify() {
  local actual profile port attempt
  kube rollout status "$target" --timeout="$ROLLOUT_TIMEOUT"
  actual="$(current_image)"
  profile="$(kube get "$target" -o "jsonpath={.spec.template.spec.containers[0].env[?(@.name=='SPRING_PROFILES_ACTIVE')].value}")"
  [[ "$profile" == "$PROFILE" ]] || { echo "Unexpected Spring profiles" >&2; return 1; }
  [[ -n "$actual" && ( -z "${IMAGE:-}" || "$IMAGE" == "$actual" ) ]] || {
    echo "Unexpected deployment image: $actual" >&2; return 1;
  }
  echo "Ready $SERVICE_NAME $actual ($profile)"
  if [[ "$SERVICE_NAME" == manglora-notification ]]; then return 0; fi
  kubectl --context="$KUBE_CONTEXT" --namespace="$K8S_NAMESPACE" port-forward --address=127.0.0.1 "service/$SERVICE_NAME" :80 > "$scratch/forward.log" 2>&1 &
  forward_pid=$!
  for ((attempt=0; attempt<30; attempt++)); do
    kill -0 "$forward_pid" 2>/dev/null || { cat "$scratch/forward.log" >&2; return 1; }
    port="$(sed -n 's/^Forwarding from 127\.0\.0\.1:\([0-9]*\) ->.*/\1/p' "$scratch/forward.log" | head -1)"
    if [[ -n "$port" ]] &&
      curl -fsS --max-time 7 "http://127.0.0.1:$port$HEALTH_PATH" |
        grep -Eq '"status"[[:space:]]*:[[:space:]]*"UP"'; then
      echo "Health check passed $HEALTH_PATH"
      return 0
    fi
    sleep 1
  done
  echo "Health check failed for $HEALTH_PATH" >&2
  return 1
}

case "$1" in
  check) preflight ;;
  verify) verify ;;
  rollback)
    kube rollout undo "$target"
    IMAGE='' verify ;;
  deploy)
    preflight
    previous="$(kube get "$target" --ignore-not-found -o 'jsonpath={.metadata.annotations.deployment\.kubernetes\.io/revision}')"
    kube apply -f "$scratch/rendered.yaml"
    # Run verification in its own shell with errexit. Only undo the revision we just applied.
    if ! bash "$K8S_DIR/deploy.sh" verify; then
      echo "Verification failed. Inspect events and logs before retrying." >&2
      kube get pods -l "app.kubernetes.io/name=$SERVICE_NAME" -o wide >&2 || true
      if [[ "$previous" =~ ^[0-9]+$ && "$(current_image)" == "$IMAGE" ]]; then
        echo "Restoring deployment revision $previous. Database migrations are unchanged." >&2
        kube rollout undo "$target" --to-revision="$previous"
        kube rollout status "$target" --timeout="$ROLLOUT_TIMEOUT"
      fi
      exit 1
    fi ;;
esac
