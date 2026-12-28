#!/usr/bin/env bash
# One-time bootstrap of the Manglora Secret. Never overwrite existing signing keys.
set -euo pipefail
set +x
source "$(dirname "$0")/environment.sh"
: "${KUBE_CONTEXT:?Set KUBE_CONTEXT explicitly}" "${MANGLORA_DB_URL:?Set the Manglora PostgreSQL JDBC URL}" "${MANGLORA_DB_USER:?Set the Manglora database role}"
kube() { kubectl --context="$KUBE_CONTEXT" --namespace="$K8S_NAMESPACE" "$@"; }
echo "Preparing manglora-secrets in $KUBE_CONTEXT / $K8S_NAMESPACE"
existing="$(kube get secret manglora-secrets --ignore-not-found -o name)"
if [[ -n "$existing" ]]; then
  echo "manglora-secrets already exists. No change."
  exit 0
fi
if [[ -z "${MANGLORA_DB_PASSWORD:-}" ]]; then
  read -r -s -p 'Manglora database password: ' MANGLORA_DB_PASSWORD
  echo
fi
export MANGLORA_DB_PASSWORD MANGLORA_DB_USER MANGLORA_DB_URL K8S_NAMESPACE
# Send the manifest directly to kubectl. No credentials in arguments, repo or temporary files.
python3 - <<'PY' | kube create -f -
import base64, binascii, json, os, secrets, sys
from urllib.parse import urlsplit, unquote

values = {k: os.environ[k] for k in ("MANGLORA_DB_PASSWORD", "MANGLORA_DB_USER", "MANGLORA_DB_URL")}
url = values["MANGLORA_DB_URL"]
db = urlsplit(url[5:])
if (not url.startswith("jdbc:postgresql://") or not db.hostname or db.username or
        unquote(db.path).strip("/").lower() in ("", "janmeter", "postgres", "template0", "template1") or
        not values["MANGLORA_DB_PASSWORD"]):
    sys.exit("Use a separate Manglora PostgreSQL database and a nonempty password.")
for name in ("MANGLORA_JWT_SECRET", "MANGLORA_OTP_KEY"):
    key = os.environ.get(name) or base64.b64encode(secrets.token_bytes(32)).decode()
    try:
        if len(base64.b64decode(key, validate=True)) < 32:
            raise ValueError
    except (ValueError, binascii.Error):
        sys.exit(name + " must be Base64 with at least 32 decoded bytes.")
    values[name] = key
if values["MANGLORA_JWT_SECRET"] == values["MANGLORA_OTP_KEY"]:
    sys.exit("JWT and OTP require independent keys.")
json.dump({"apiVersion":"v1", "kind":"Secret", "type":"Opaque",
           "metadata":{"name":"manglora-secrets", "namespace":os.environ["K8S_NAMESPACE"]},
           "stringData":values}, sys.stdout)
PY
