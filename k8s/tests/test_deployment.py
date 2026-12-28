"""Exercise real Kustomize rendering and simulated rollouts without a registry or cluster."""
import os
from pathlib import Path
import re
import shutil
import subprocess
import tempfile
import unittest

ROOT = Path(__file__).resolve().parents[2]
K8S = ROOT / "k8s"
IMAGE = "docker.io/ananddikule/manglora-service:42-abcdef01"

# Only 'kubectl kustomize' runs the actual CLI. All other invocations are recorded locally.
STUB = r'''#!/usr/bin/env python3
import base64, json, os, sys, time
from pathlib import Path
cli, args = Path(sys.argv[0]).name, sys.argv[1:]
if cli == "kubectl" and args[:1] == ["kustomize"]:
    os.execv(os.environ["REAL_KUBECTL"], ["kubectl"] + args)
with open(os.environ["CALL_LOG"], "a") as out:
    print(cli, *args, file=out)
if cli == "docker":
    sys.exit()
if cli == "curl":
    assert args[-1] == "http://127.0.0.1:17777/manglora-service/health/check"
    print('{"status":"UP"}')
    sys.exit()
assert args[:2] == ["--context=fake-dev", "--namespace=default"]
a = args[2:]
if a[:2] == ["get","secret"]:
    if "--ignore-not-found" in a:
        if os.environ.get("DENY_LOOKUP"): sys.exit("Forbidden")
        if os.environ.get("EXISTS"): print("secret/manglora-secrets")
    elif os.environ.get("NO_KEYS") != a[2]:
        print(".dockerconfigjson", "MANGLORA_DB_URL", "MANGLORA_DB_USER", "MANGLORA_DB_PASSWORD",
              "MANGLORA_OTP_KEY","MANGLORA_JWT_SECRET", "META_WHATSAPP_TOKEN","META_WHATSAPP_GRAPH_VERSION",
              "META_WHATSAPP_PHONE_NUMBER_ID","META_WHATSAPP_OTP_TEMPLATE",
              "MANGLORA_SMTP_HOST","MANGLORA_SMTP_USERNAME","MANGLORA_SMTP_PASSWORD", sep="\n")
elif a == ["create","-f","-"]:
    obj=json.load(sys.stdin)
    assert obj["metadata"]=={"name":"manglora-secrets","namespace":"default"}
    values=obj["stringData"]
    for name in ("MANGLORA_DB_USER", "MANGLORA_DB_URL", "MANGLORA_JWT_SECRET"):
        if name in os.environ: assert values[name] == os.environ[name]
    for key in ("MANGLORA_JWT_SECRET", "MANGLORA_OTP_KEY"):
        assert len(base64.b64decode(values[key], validate=True)) >= 32
    assert values["MANGLORA_JWT_SECRET"] != values["MANGLORA_OTP_KEY"]
    assert values["MANGLORA_DB_PASSWORD"]=="_local_fixture_"
    print("Created test secret")
elif a[:1] == ["get"]:
    if "revision" in a[-1]: print(os.environ.get("REVISION","3"))
    if ".image" in a[-1]: print(os.environ.get("LIVE_IMAGE",os.environ["IMAGE"]))
    if "SPRING_PROFILES_ACTIVE" in a[-1]: print(os.environ.get("LIVE_PROFILE","dev,kubernetes"))
elif a[:1] == ["apply"]:
    assert os.environ["IMAGE"] in Path(a[-1]).read_text()
    if "--dry-run=server" in a and os.environ.get("DRY_FAIL"): sys.exit(1)
elif a[:1] == ["port-forward"]:
    print("Forwarding from 127.0.0.1:17777 -> 8080",flush=True)
    time.sleep(60)
else:
    assert a[0] in ("auth","rollout"),a
'''

class DeployTests(unittest.TestCase):
    def setUp(self):
        folder = tempfile.TemporaryDirectory()
        self.addCleanup(folder.cleanup)
        work = Path(folder.name)
        self.log = work / "calls"
        self.env = dict(PATH=str(work) + os.pathsep + os.environ["PATH"],
                        HOME=str(work), REAL_KUBECTL=shutil.which("kubectl") or "",
                        CALL_LOG=str(self.log), KUBE_CONTEXT="fake-dev", IMAGE=IMAGE)
        for cli in ("kubectl", "curl", "docker"):
            path = work / cli
            path.write_text(STUB)
            path.chmod(0o755)

    def invoke(self, *args, success=True, script="deploy.sh", **env):
        result = subprocess.run(["bash", str(K8S / script), *args], env={**self.env, **env},
                                cwd=ROOT, text=True, stdout=subprocess.PIPE, stderr=subprocess.PIPE,
                                timeout=30)
        self.assertEqual(result.returncode == 0, success, result.stderr + result.stdout[:500])
        return result.stdout

    def calls(self):
        return self.log.read_text() if self.log.exists() else ""

    def test_real_dev_renderer(self):
        out = self.invoke("render")
        self.assertIn("type: ClusterIP", out)
        self.assertNotIn("nodePort:", out)
        self.assertIn("image: " + IMAGE, out)
        self.assertIn("value: dev,kubernetes", out)
        self.assertIn("name: manglora-secrets", out)
        self.assertNotIn("kind: Secret", out)
        self.assertNotIn("janmeter", out)
        self.assertEqual(out.count("path: /manglora-service/health/check"), 2)
        self.assertIn("tcpSocket:", out.split("livenessProbe:", 1)[1])
        generated = re.search(r"name: (manglora-config-[a-z0-9]+)", out).group(1)
        self.assertEqual(out.count(generated), 2)
        self.assertIn("MANGLORA_LIQUIBASE_CONTEXTS: schema", out)
        self.assertIn("MANGLORA_KAFKA_SERVERS: kafka:9092", out)
        self.assertIn("readOnlyRootFilesystem: true", out)
        self.assertIn("automountServiceAccountToken: false", out)

    def test_nodeport_is_opt_in(self):
        out = self.invoke("render", INTERNAL_ONLY="false")
        self.assertIn("nodePort: 30010", out)
        self.assertIn("targetPort: http", out)
        self.assertIn("containerPort: 8080", out)
        self.assertIn("type: NodePort", out)

    def test_developer_otp_is_switchable_and_scoped_to_jenkins_dev(self):
        pipeline = (ROOT / "Jenkinsfile").read_text()
        self.assertIn("booleanParam(name: 'DEV_TEST_OTP', defaultValue: true", pipeline)
        self.assertIn("env.MANGLORA_OTP_TEST_MODE = params.DEV_TEST_OTP", pipeline)
        enabled = self.invoke("render", INTERNAL_ONLY="false", MANGLORA_OTP_TEST_MODE="true")
        disabled = self.invoke("render", INTERNAL_ONLY="false", MANGLORA_OTP_TEST_MODE="false")
        self.assertEqual(self.invoke("render", INTERNAL_ONLY="false"), disabled)
        self.assertIn('MANGLORA_OTP_TEST_MODE: "true"', enabled)
        self.assertIn('MANGLORA_OTP_TEST_MODE: "false"', disabled)
        config = r"name: (manglora-config-[a-z0-9]+)"
        self.assertNotEqual(re.search(config, enabled)[1], re.search(config, disabled)[1])
        self.invoke("render", MANGLORA_OTP_TEST_MODE="invalid", success=False)
        self.invoke("render", DEPLOY_ENVIRONMENT="prod", MANGLORA_OTP_TEST_MODE="true", success=False)

    def test_invalid_parameters_fail_before_use(self):
        for args in (dict(IMAGE=""), dict(IMAGE="x/y:latest"), dict(IMAGE="x/y:tag\nfoo"),
                     dict(DEPLOY_ENVIRONMENT="prod"), dict(INTERNAL_ONLY="typo"), dict(KUBE_CONTEXT="")):
            self.invoke("deploy", success=False, **args)
        self.assertEqual(self.calls(), "")

    def test_build_and_deploy(self):
        self.invoke(script="build-image.sh")
        self.invoke("deploy")
        calls = self.calls()
        self.assertIn("docker build --pull -t " + IMAGE, calls)
        self.assertLess(calls.index("apply --dry-run=server"), calls.index("apply -f"))
        self.assertIn("rollout status deployment/manglora-service", calls)
        self.assertIn("/manglora-service/health/check", calls)
        self.assertNotIn("rollout undo", calls)
        self.assertNotIn("create secret", calls)

    def test_preflight_does_not_commit_on_failure(self):
        self.invoke("deploy", NO_KEYS="manglora-secrets", success=False)
        self.invoke("deploy", DRY_FAIL="yes", success=False)
        self.assertNotIn("apply -f", self.calls())

    def test_unhealthy_revision_restores_prior_version(self):
        self.invoke("deploy", LIVE_PROFILE="dev", success=False)
        self.assertIn("rollout undo deployment/manglora-service --to-revision=3", self.calls())

    def test_no_rollback_for_first_install_or_superseded_version(self):
        self.invoke("deploy", LIVE_PROFILE="dev", REVISION="", success=False)
        self.invoke("deploy", LIVE_IMAGE="another/checkout:55", success=False)
        self.assertNotIn("rollout undo", self.calls())

    def test_setup_does_not_expose_or_replace_keys(self):
        config = dict(MANGLORA_DB_URL="jdbc:postgresql://db:5432/mangalora",
                      MANGLORA_DB_USER="test", MANGLORA_DB_PASSWORD="_local_fixture_")
        self.invoke(script="setup-dev.sh", EXISTS="yes", **config)
        self.assertNotIn("create -f", self.calls())
        out = self.invoke(script="setup-dev.sh", **config)
        self.assertIn("Created test secret", out)
        self.assertNotIn("_local_fixture_", self.calls() + out)

    def test_jenkins_prepares_api_secret_before_preflight(self):
        pipeline = (ROOT / "Jenkinsfile").read_text()
        bootstrap = pipeline.index("bash k8s/setup-dev.sh")
        self.assertLess(bootstrap, pipeline.index("bash k8s/deploy.sh check"))
        bindings = re.findall(r"string\(credentialsId: '([^']+)', variable: '([^']+)'\)", pipeline[:bootstrap])
        self.assertCountEqual(bindings, [("manglora-db-username", "MANGLORA_DB_USER"),
                                         ("manglora-db-password", "MANGLORA_DB_PASSWORD")])
        self.assertIn("unset MANGLORA_JWT_SECRET MANGLORA_OTP_KEY", pipeline[:bootstrap])
        out = self.invoke(script="setup-dev.sh", MANGLORA_DB_URL="jdbc:postgresql://db:5432/mangalora",
                          MANGLORA_DB_USER="fixture_role", MANGLORA_DB_PASSWORD="_local_fixture_")
        self.assertIn("Created test secret", out)
        for value in ("_local_fixture_", "fixture_role"):
            self.assertNotIn(value, self.calls() + out)

    def test_setup_stops_on_denied_lookup_or_bad_key(self):
        config = dict(MANGLORA_DB_URL="jdbc:postgresql://db:5432/mangalora",
                      MANGLORA_DB_USER="test", MANGLORA_DB_PASSWORD="_local_fixture_")
        self.invoke(script="setup-dev.sh", success=False, DENY_LOOKUP="yes", **config)
        self.assertNotIn("create -f", self.calls())
        out = self.invoke(script="setup-dev.sh", success=False, MANGLORA_JWT_SECRET="short", **config)
        self.assertNotIn("Created test secret", out)

    @unittest.skipUnless((ROOT.parent / "manglora_ai_notificationservice/k8s/dev").is_dir(),
                         "notification service is a separate checkout")
    def test_internal_worker_rollout_waits_for_api(self):
        env = dict(MANGLORA_COMPONENT="notification", IMAGE=IMAGE.replace("service", "notification"))
        rendered = self.invoke("render", INTERNAL_ONLY="false", **env)
        self.assertNotIn("kind: Service", rendered)
        self.assertIn("containerPort: 8081", rendered)
        self.assertNotIn("MANGLORA_JWT_SECRET", rendered)
        self.assertIn("name: manglora-notification-secrets", rendered)
        self.invoke(script="build-image.sh", **env)
        self.invoke("deploy", **env)
        calls = self.calls()
        self.assertIn("--build-context shared=", calls)
        self.assertLess(calls.index("rollout status deployment/manglora-service"), calls.index("apply -f"))
        self.assertIn("rollout status deployment/manglora-notification", calls)
        self.assertNotIn("port-forward", calls)

    def test_local_config_excluded_from_api_image(self):
        recipe = (ROOT / "Dockerfile").read_text()
        self.assertIn("COPY shared-entities/src/main/", recipe)
        self.assertIn("COPY src/main/resources/application-dev.properties", recipe)
        self.assertIn("src/main/resources/application.properties", (ROOT / ".dockerignore").read_text())
        self.assertNotRegex(recipe, r"(?m)^COPY (\.|src/?|src/main/resources/?|src/main/resources/application\.properties) ")
        for path in K8S.glob("*.sh"):
            subprocess.run(["bash", "-n", str(path)], check=True)


if __name__ == "__main__":
    unittest.main()
