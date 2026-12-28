# Deploy Manglora dev alongside Janmeter

Run these commands from the API checkout, the directory containing `gradlew` and `Jenkinsfile`. Use the existing Janmeter **dev** cluster. These steps deploy the Manglora API and optionally its notification worker. They leave Janmeter, its secrets, PostgreSQL and Kafka installations alone.

| Setting | Dev deployment |
| --- | --- |
| Namespace | `default`, matching Janmeter dev |
| Registry | `docker.io/ananddikule/manglora-service` |
| Spring profiles | `dev,kubernetes` |
| API | `manglora-service:80` → container `8080` |
| Health | `/manglora-service/health/check` |
| Initial access | ClusterIP with localhost port forwarding |
| Optional LAN access | TCP `30010` on the Kubernetes node |
| Worker | `manglora-notification`, internal TCP `8081`, no Service |
| Shared Kafka | `kafka:9092` in the dev namespace |

## 1. Check the target

Jenkins targets the `janmeter` context in the `janmeter-kubeconfig` file credential and the `default` namespace. Context names belong to each kubeconfig. Your Ubuntu shell can use a different name for the same cluster.

For read-only checks on the Ubuntu K3s server, use its own configuration. These commands leave the shell's current context unchanged.

```bash
sudo k3s kubectl --kubeconfig=/etc/rancher/k3s/k3s.yaml config current-context
sudo k3s kubectl --kubeconfig=/etc/rancher/k3s/k3s.yaml -n default get service kafka
sudo k3s kubectl --kubeconfig=/etc/rancher/k3s/k3s.yaml -n default get secret dockerhub-registry -o name
```

For manual deployment only, choose the same dev cluster explicitly in your own kubeconfig. Replace the example context with the name shown by kubectl.

```bash
kubectl config get-contexts
export KUBE_CONTEXT='YOUR_JANMETER_DEV_CONTEXT'
export K8S_NAMESPACE=default
manglora_kubectl() {
  kubectl --context="$KUBE_CONTEXT" --namespace="$K8S_NAMESPACE" "$@"
}
manglora_kubectl get service kafka
manglora_kubectl get secret dockerhub-registry -o name
kubectl --context="$KUBE_CONTEXT" get services -A -o wide
```

Create the Manglora repositories on Docker Hub if needed. Confirm that the registry pull secret can read them. Jenkins needs get/list/watch and create/patch access for the dev workloads, read access to the named secrets and permission to create `pods/portforward`. Janmeter's existing dev deployer role includes these permissions. The deployment never replaces its registry secret. If you lack cluster-wide service listing permissions, the server dry run also checks NodePort allocation.

Janmeter uses ports 30000 and 30001. Its Kafka UI may use 30080. Check that 30010 is free before enabling LAN access. Adjust `dev/nodeport.yaml` if necessary.

The Janmeter repository treats GKE as a separate UAT environment. For a dev cluster with separate infrastructure namespaces, use a pod-reachable PostgreSQL host such as `postgresql.database.svc.cluster.local` and change the Kafka address in both config files to `kafka.messaging.svc.cluster.local:9092`. Confirm the broker advertises a resolvable address. This pipeline targets dev and makes no changes to UAT or production.

## 2. Prepare the database and keys once

Use a dedicated `mangalora` database and a Manglora role that owns its tables and can migrate the public schema. Back up an existing database before deployment. Jenkins uses `jdbc:postgresql://192.168.0.105:5432/mangalora`. Confirm that PostgreSQL accepts connections from the pod network.

### Jenkins setup

Use these **Secret text** credentials for the first build.

| Jenkins ID | Value |
| --- | --- |
| `manglora-db-username` | Manglora PostgreSQL role |
| `manglora-db-password` | Password for that role |

Jenkins checks for `manglora-secrets` before the deployment check. If absent, it binds the two database credentials and runs `k8s/setup-dev.sh`. The script generates separate random JWT and OTP keys and stores them in the Kubernetes Secret. This first build needs permission to create Secrets in `default`. If the deployer has read-only access to Secrets, have a cluster operator run the manual setup below once. A failed lookup stops the build.

Later builds leave the existing Secret untouched, even if Jenkins credentials change. For rotation, update the relevant keys in Kubernetes deliberately and restart affected workloads. Preserve the OTP key across deployments.

### Manual alternative

From the API checkout with the dev context selected, run the following once.

```bash
export MANGLORA_DB_URL='jdbc:postgresql://192.168.0.105:5432/mangalora'
export MANGLORA_DB_USER='YOUR_MANGLORA_DATABASE_ROLE'
bash k8s/setup-dev.sh
```

The script prompts privately for the database password and creates `manglora-secrets`. It generates distinct random JWT and OTP keys once. To retain existing keys, supply `MANGLORA_JWT_SECRET` and `MANGLORA_OTP_KEY` through your secret manager before setup. Each must contain at least 32 random bytes encoded in Base64. Back up the keys securely. Re-running the script preserves existing secrets. Only the API receives the JWT key.

**Local settings stay unchanged.** Normal local runs use the existing `application.properties`. The single `dev` profile uses a test OTP. The container loads `application-dev.properties` with the two profiles `dev,kubernetes`. Docker copies only the deployment properties. Avoid packaging a local Gradle JAR into an image because that JAR can include local credentials.

**Temporary registration testing.** The Jenkins dev job enables `DEV_TEST_OTP` by default. Register with a test email and mobile number, then enter `000000` on the verification screen. No notification worker is needed for this mode. Anyone with access to the endpoint can register unverified contact details. Restrict tunnel access to testers and use disposable accounts.

To restore delivery, uncheck `DEV_TEST_OTP` in **Build with Parameters**, redeploy and start a fresh registration. This does not retroactively verify test accounts. Manual deployments default to real delivery unless `MANGLORA_OTP_TEST_MODE=true` is set. The deployment switch applies only to the API with exactly the `dev,kubernetes` profiles.

The API runs Liquibase before readiness. The default context `schema` skips optional Omerga demo fixtures. For a dedicated demo database, change `MANGLORA_LIQUIBASE_CONTEXTS` in `k8s/dev/config.env` to `omerga-demo` and redeploy. Changing the context later does not delete seeded records. Kustomize changes the ConfigMap name when configuration changes, triggering a rollout.

The dev planner uses `qwen3:4b` on the Ubuntu host at `http://192.168.0.105:11434`. Run `ollama pull qwen3:4b` on that host if the model is missing. The API pod must be able to reach `OLLAMA_BASE_URL`. If Ollama is unavailable, the planner can still calculate package combinations. To disable model calls, set `PLANNER_AI_ENABLED=false` in `k8s/dev/config.env` and redeploy.

## 3. Deploy the API

### Jenkins

1. Create a separate Pipeline from SCM job for `ananddikule/manglora-backend-services`, branch `main`, script path `Jenkinsfile`. Select `github-janmeter` for Git checkout. The pipeline uses `dockerhub-credentials` for the Docker Hub push only.
2. Use an agent with Docker, Git, Bash, Python 3, curl, kubectl with Kustomize, and a full JDK 17 or 21. Check `javac -version` as the Jenkins user. Gradle uses the active JDK for tests and compiles the API and shared entities with `--release 17`. The Docker build and runtime stay on Java 17. Confirm the kubeconfig points to the dev cluster.
3. Keep **INTERNAL_ONLY** selected on first deploy. Jenkins checks the manifests and access, tests the API, builds and pushes a unique build-number/commit tag, applies the resources and verifies health.
4. After step 4 below, clear **INTERNAL_ONLY** for builds that should expose the NodePort. Selecting it again returns the service to ClusterIP.

### Manual alternative

Run on a machine with Docker Hub push access. On Apple Silicon targeting an x86 Ubuntu node, also export `TARGET_PLATFORM=linux/amd64` before building. Use a new tag for each build.

```bash
export IMAGE="docker.io/ananddikule/manglora-service:$(date -u +%Y%m%d%H%M%S)-$(git rev-parse --short=8 HEAD)"
export INTERNAL_ONLY=true
python3 k8s/tests/test_deployment.py
./gradlew --no-daemon test
bash k8s/deploy.sh render
bash k8s/deploy.sh check
docker login
bash k8s/build-image.sh
docker push "$IMAGE"
bash k8s/deploy.sh deploy
```

`render` is offline. `check` verifies the named secrets, permissions and a server-side dry run. `deploy` repeats these checks before applying. For an existing image you can skip building and pushing and set `IMAGE` to its full tagged reference. Run the deployment script rather than applying the unrendered bootstrap image.

## 4. Verify and enable access

```bash
manglora_kubectl get deployment,service manglora-service
manglora_kubectl port-forward --address=127.0.0.1 service/manglora-service 18080:80
```

In a second terminal, run `curl -fsS http://127.0.0.1:18080/manglora-service/health/check`. Expect HTTP 200 and `{"status":"UP"}`. The endpoint checks PostgreSQL. Liveness uses TCP to avoid repeated restarts on database outages.

**Change the initial Super Admin password before exposing a freshly seeded database.** Use the forwarded URL in your API client. Sign in via `POST /manglora-service/api/auth/login`, then use the bearer token with `POST /manglora-service/api/auth/account` and JSON fields `currentPassword` and `newPassword`. Check that the new password works. Close the port forward with Ctrl+C.

To enable the LAN endpoint manually, reuse the deployed API image tag.

```bash
INTERNAL_ONLY=false bash k8s/deploy.sh deploy
manglora_kubectl get service manglora-service
```

For a LAN node on 192.168.0.105, check `http://192.168.0.105:30010/manglora-service/health/check`. Restrict the NodePort to the intended network. Use HTTPS at a reverse proxy or Ingress for remote clients. Android's URL is managed separately.

## 5. Enable registration notifications

Existing users can sign in without the worker. Registrations with real codes require the delivery worker, Kafka topic `manglora.registration.otp.v1`, a configured Meta authentication template and, by default, SMTP. Verify Kafka topic creation or provision that topic on the existing dev broker. The worker validates the API schema and updates the OTP outbox.

The worker source is a separate folder. The API Jenkins job builds only the API. Build the worker on a machine with both checkouts, using Docker BuildKit with named build contexts. It compiles against the API's `shared-entities` directory.

Save the following entries in a private, mode-600 env file outside both repositories. Provide the actual values without shell quotes. For WhatsApp-only registration, set `MANGLORA_OTP_EMAIL_ENABLED=false` in the API config, redeploy the API and omit the SMTP entries.

```dotenv
META_WHATSAPP_GRAPH_VERSION=
META_WHATSAPP_PHONE_NUMBER_ID=
META_WHATSAPP_TOKEN=
META_WHATSAPP_OTP_TEMPLATE=
META_WHATSAPP_LANGUAGE=en_US
MANGLORA_SMTP_HOST=
MANGLORA_SMTP_PORT=587
MANGLORA_SMTP_USERNAME=
MANGLORA_SMTP_PASSWORD=
MANGLORA_SMTP_FROM=
```

```bash
manglora_kubectl create secret generic manglora-notification-secrets \
  --from-env-file="$HOME/.config/manglora/notifications.env"
(
  export MANGLORA_COMPONENT=notification
  export NOTIFICATION_DIR="$PWD/../manglora_ai_notificationservice"
  export IMAGE="docker.io/ananddikule/manglora-notification:$(date -u +%Y%m%d%H%M%S)"
  "$NOTIFICATION_DIR/gradlew" -p "$NOTIFICATION_DIR" -PmangloraSharedDir="$PWD/shared-entities" test
  bash k8s/deploy.sh check
  bash k8s/build-image.sh
  docker push "$IMAGE"
  bash k8s/deploy.sh deploy
)
```

The worker waits for the API rollout check and exposes no NodePort. Its TCP probe covers process startup. Test delivery separately with a consenting test recipient. Keep its `k8s/dev/config.env` Kafka address aligned with the API.

## Troubleshooting and rollback

```bash
manglora_kubectl get pods -l app.kubernetes.io/name=manglora-service
manglora_kubectl logs deployment/manglora-service --tail=80
manglora_kubectl rollout history deployment/manglora-service
bash k8s/deploy.sh verify
```

To restore the previous deployment deliberately, use `bash k8s/deploy.sh rollback`. A verification failure automatically attempts to restore the prior revision if the failed image is still current. The first deploy has no prior revision. Deployment rollback does not undo database migrations, Service changes or Secret edits. Retain older generated ConfigMaps for revision rollback. After an intentional Secret change, restart the affected deployments.

Each workload starts with one replica and permits one extra pod during a rolling update. Each API pod can use four database connections and each worker three. Budget for up to 14 pooled connections if both rollouts overlap, plus migration and other server clients. Verify available capacity before scaling.
