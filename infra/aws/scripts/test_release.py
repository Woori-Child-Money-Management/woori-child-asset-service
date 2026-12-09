"""Protocol, Git packaging and AWS-controller simulation. Never contacts AWS."""
import copy
import importlib.util
import io
import json
import os
import subprocess
import sys
import tarfile
import tempfile
import unittest
from pathlib import Path
from unittest.mock import patch

sys.path.insert(0, str(Path(__file__).resolve().parent))
import release_lib as lib
from release_protocol import release_env


def load(name):
    spec = importlib.util.spec_from_file_location(name.replace("-", "_"), Path(__file__).with_name(name + ".py"))
    module = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(module)
    return module


manifest_script = load("create-release-manifest")
package_script = load("package-release")
build = load("build-release")
deploy = load("deploy-release")
A, B = "a" * 40, "b" * 40
DIGEST = "sha256:" + "d" * 64


def manifest(commit=A, status="SUCCEEDED"):
    return {"schema_version": 1, "status": status, "environment": "prod", "release_sha": commit,
            "ecr_registry": lib.REGISTRY,
            "images": {name: {"tag": commit, "digest": DIGEST} for name in lib.SERVICES},
            "artifact": {"bucket": lib.BUCKET, "key": f"releases/{commit}/deployment.tar.gz",
                         "version_id": "artifact-v1", "sha256": lib.checksum(b"archive")}}


def archive(members=None):
    output = io.BytesIO()
    with tarfile.open(fileobj=output, mode="w:gz") as tar:
        for name, data, kind in members or [(lib.PREFIX + name, b"content\n", tarfile.REGTYPE) for name in lib.FILES]:
            info = tarfile.TarInfo(name)
            info.type = kind
            info.linkname = "/etc/passwd" if kind in (tarfile.SYMTYPE, tarfile.LNKTYPE) else ""
            info.size = len(data) if kind == tarfile.REGTYPE else 0
            tar.addfile(info, io.BytesIO(data) if info.size else None)
    return output.getvalue()


class ProtocolTest(unittest.TestCase):
    def test_legacy_v1_manifest(self):
        self.assertEqual(lib.validate_manifest(manifest(), successful=True)["release_sha"], A)

    def test_http_checks_health_and_csrf_payload_without_logging_tokens(self):
        lib.validate_http_response('/api/health', 200, 200, b'{"status":"UP"}')
        lib.validate_http_response('/api/v1/auth/csrf', 200, 200,
                                   b'{"data":{"headerName":"X-XSRF-TOKEN","token":"synthetic"}}')
        for path, code, data in (('/api/health', 200, b'{"status":"DOWN"}'),
                                 ('/api/v1/auth/csrf', 200, b'{"data":{}}'),
                                 ('/api/v1/me', 200, b'{}')):
            with self.subTest(path=path), self.assertRaises(RuntimeError):
                lib.validate_http_response(path, 401 if path=='/api/v1/me' else 200, code, data)

    def test_independent_artifact_and_image_commits(self):
        value = manifest(B)
        value["images"]["backend"]["tag"] = A
        value["artifact"]["key"] = f"releases/{A}/deployment.tar.gz"
        lib.validate_manifest(value)

    def test_invalid_contracts(self):
        for path, value in ((('schema_version',), 2), (('environment',), 'test'),
                            (('status',), 'FAILED'), (('release_sha',), '../bad'),
                            (('ecr_registry',), 'attacker.example'),
                            (('artifact', 'bucket'), 'other'), (('artifact', 'key'), '../other'),
                            (('artifact', 'version_id'), 'null'), (('artifact', 'version_id'), 'x\ny'),
                            (('artifact', 'sha256'), 'bad'), (('images', 'backend', 'digest'), 'bad'),
                            (('images', 'frontend', 'tag'), 'latest')):
            with self.subTest(path=path):
                m = manifest()
                target = m
                for key in path[:-1]: target = target[key]
                target[path[-1]] = value
                with self.assertRaises(ValueError): lib.validate_manifest(m)

    def test_candidate_is_not_successful(self):
        with self.assertRaises(ValueError): lib.validate_manifest(manifest(status="CANDIDATE"), successful=True)

    def test_legacy_common_image_tag_is_retained(self):
        self.assertIn(f"IMAGE_TAG={A}\n".encode(), release_env(manifest()))

    def test_independent_tags_and_digests(self):
        m = manifest()
        m["images"]["frontend"]["tag"] = B
        env = release_env(m).decode()
        self.assertNotIn("\nIMAGE_TAG=", env)
        self.assertIn(f"FRONTEND_IMAGE_TAG={B}\n", env)
        self.assertIn(f"BACKEND_IMAGE_DIGEST={DIGEST}\n", env)

    def test_candidate_separates_database_and_release_versions(self):
        plan = {"target_sha": B, "previous_release_sha": A,
                "services": {s: {"target_tag": A} for s in lib.SERVICES}}
        candidate = manifest_script.create_candidate(plan, manifest(), {"ETag": '"base"', "VersionId": "v1"},
                                                     manifest()["images"], manifest()["artifact"],
                                                     {"snapshot": {"source_commit": A}}, "42")
        self.assertEqual(candidate["status"], "CANDIDATE")
        self.assertEqual(candidate["release_sha"], B)
        self.assertIsNone(candidate["succeeded_at_utc"])
        self.assertEqual(candidate["database"]["snapshot"]["source_commit"], A)

    def test_candidate_plan_image_mismatch(self):
        plan = {"target_sha": B, "previous_release_sha": A,
                "services": {s: {"target_tag": B} for s in lib.SERVICES}}
        with self.assertRaises(ValueError):
            manifest_script.create_candidate(plan, manifest(), {}, manifest()["images"], {}, {}, "42")

    def test_all_allowlisted_files(self):
        self.assertEqual(set(lib.archive_files(archive())), {lib.PREFIX + name for name in lib.FILES})

    def test_legacy_archive_is_explicit(self):
        data = archive([(lib.PREFIX + name, b"ok\n", tarfile.REGTYPE) for name in lib.FILES[:5]])
        lib.archive_files(data, legacy=True)
        with self.assertRaises(ValueError): lib.archive_files(data)

    def test_archive_rejects_traversal_and_unknown_members(self):
        for name in ('../escape', '/etc/passwd', 'infra/aws/deploy/../../escape',
                     'infra\\aws\\deploy\\file', 'infra/aws/deploy/.env', 'infra/aws/deploy/unknown.sh'):
            with self.subTest(name=name), self.assertRaises(ValueError):
                lib.archive_files(archive([(name, b"x", tarfile.REGTYPE)]))

    def test_archive_rejects_links_devices_duplicates_crlf_empty_binary(self):
        name = lib.PREFIX + lib.FILES[0]
        for kind in (tarfile.SYMTYPE, tarfile.LNKTYPE, tarfile.CHRTYPE, tarfile.FIFOTYPE):
            with self.subTest(kind=kind), self.assertRaises(ValueError):
                lib.archive_files(archive([(name, b"", kind)]))
        for content in (b"", b"a\r\n", b"a\0b", b"\xff"):
            with self.subTest(content=content), self.assertRaises((ValueError, UnicodeDecodeError)):
                lib.archive_files(archive([(name, content, tarfile.REGTYPE)]))
        with self.assertRaises(ValueError):
            lib.archive_files(archive([(name, b"ok", tarfile.REGTYPE)] * 2))

    def test_archive_size_limit(self):
        with self.assertRaises(ValueError):
            lib.archive_files(archive([(lib.PREFIX + lib.FILES[0], b"x" * (512 * 1024 + 1), tarfile.REGTYPE)]))

    def test_put_requires_condition(self):
        with self.assertRaises(ValueError): lib.put_object("state/current.json", b"{}")

    def test_immutable_upload_rerun_same_bytes(self):
        with patch.object(lib, "put_object", side_effect=lib.AwsError("s3api", "put-object", "PreconditionFailed")), \
             patch.object(lib, "get_object", return_value=(b"same", {"VersionId": "v1"})):
            self.assertEqual(lib.immutable_upload("release", b"same", "text/plain")["VersionId"], "v1")
            with self.assertRaises(RuntimeError): lib.immutable_upload("release", b"different", "text/plain")

    def test_access_denied_is_never_treated_as_missing(self):
        with patch.object(lib, "get_object", side_effect=lib.AwsError("s3api", "get-object", "AccessDenied")):
            with self.assertRaises(lib.AwsError): lib.get_optional("state/current.json")

    def test_existing_sha_skips_docker_build(self):
        with patch.object(build, "image_digest", return_value=DIGEST), patch.object(build, "run") as run:
            self.assertEqual(build.build_image("frontend", B, A), DIGEST)
            run.assert_not_called()

    def test_build_contexts_and_auth_arguments(self):
        for service in lib.SERVICES:
            with self.subTest(service=service), \
                 patch.object(build, "image_digest", side_effect=[lib.AwsError("ecr", "describe-images", "ImageNotFoundException"), DIGEST]), \
                 patch.object(build, "run") as run:
                self.assertEqual(build.build_image(service, B, A), DIGEST)
                args = run.call_args.args[0]
                self.assertEqual(args[-1], "frontend" if service == "frontend" else "backend")
                self.assertIn("--provenance=false", args)
                if service == "frontend":
                    self.assertIn("nginx_config=infra/aws/deploy", args)
                    self.assertIn("VITE_AUTH_ENABLED=true", args)
                    self.assertIn("VITE_DEMO_ENABLED=true", args)

    def test_ecr_error_does_not_trigger_build(self):
        with patch.object(build, "image_digest", side_effect=lib.AwsError("ecr", "describe-images", "AccessDenied")), \
             patch.object(build, "run") as run:
            with self.assertRaises(lib.AwsError): build.build_image("frontend", B, A)
            run.assert_not_called()

    def test_flyway_checksum_normalizes_bom_and_line_endings(self):
        self.assertEqual(lib.flyway_checksum(b"SELECT 1;\nSELECT 2;\n"),
                         lib.flyway_checksum(b"\xef\xbb\xbfSELECT 1;\r\nSELECT 2;\r\n"))

    def test_database_history_requires_applied_matching_checksums(self):
        snapshot = {"flyway_checksums": {
            "backend/src/main/resources/db/migration/V1__app.sql": 123,
            "infra/database/mock/migration/V1__mock.sql": -456}}
        history = {"backend": ["DB_CONNECTED", "HISTORY\t1\t1\tV1__app.sql\t123\ttrue"],
                   "mock-finance": ["DB_CONNECTED", "MOCK_HTTP_DB_CONNECTED", "HISTORY\t1\t1\tV1__mock.sql\t-456\ttrue"]}
        lib.validate_db_history(history, snapshot)
        for service, replacement in (("backend", ["DB_CONNECTED"]),
                                     ("backend", ["DB_CONNECTED", "HISTORY\t1\t1\tV1__app.sql\t999\ttrue"]),
                                     ("mock-finance", ["DB_CONNECTED", "HISTORY\t1\t1\tV1__mock.sql\t-456\ttrue"]),
                                     ("backend", ["DB_CONNECTED", "HISTORY\t1\t1\tV1__app.sql\t123\tfalse"])):
            changed = copy.deepcopy(history)
            changed[service] = replacement
            with self.subTest(service=service, replacement=replacement), self.assertRaises(ValueError):
                lib.validate_db_history(changed, snapshot)

    def test_unexpected_recreation_requires_recorded_config_exception(self):
        before = {"i-a": {"images": {name: {"container_id": "before"} for name in lib.SERVICES}}}
        after = copy.deepcopy(before)
        after["i-a"]["images"]["backend"]["container_id"] = "after"
        with self.assertRaises(RuntimeError): deploy.compare_containers(before, after, manifest(), manifest())
        after["i-a"]["reconciliation"] = {"tls_changed": True}
        self.assertTrue(deploy.compare_containers(before, after, manifest(), manifest())["i-a"]["backend"]["configuration_exception"])

    def test_no_change_build_does_not_login_build_or_upload(self):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            lib.write_json(root / "plan.json", {"target_sha": B, "deployment_required": False})
            lib.write_json(root / "previous.json", manifest())
            lib.write_json(root / "previous-meta.json", {"ETag": '"same"'})
            with patch.object(build, "get_object", return_value=(lib.canonical(manifest()), {"ETag": '"same"'})), \
                 patch.object(build, "run") as run, patch.object(build, "immutable_upload") as upload:
                build.build_release(root, B)
                run.assert_not_called()
                upload.assert_not_called()


class GitPackageTest(unittest.TestCase):
    def setUp(self):
        self.temp = tempfile.TemporaryDirectory()
        self.addCleanup(self.temp.cleanup)
        self.root = Path(self.temp.name)
        self.cwd = Path.cwd()
        os.chdir(self.root)
        self.addCleanup(os.chdir, self.cwd)
        self.git("init", "-q")
        self.git("config", "user.name", "Release Test")
        self.git("config", "user.email", "release@example.test")
        self.git("config", "commit.gpgsign", "false")
        self.git("config", "core.autocrlf", "false")
        for name in lib.FILES:
            p = self.root / lib.PREFIX / name
            p.parent.mkdir(parents=True, exist_ok=True)
            p.write_bytes(b"committed\n")
        self.commit = self.save()

    def git(self, *args):
        return subprocess.check_output(["git", *args], stderr=subprocess.PIPE).decode().strip()

    def save(self):
        self.git("add", "-A")
        self.git("commit", "-qm", "test")
        return self.git("rev-parse", "HEAD")

    def test_deterministic_and_excludes_worktree_and_untracked_files(self):
        first = package_script.package(self.commit)
        (self.root / lib.PREFIX / lib.FILES[0]).write_bytes(b"uncommitted\r\n")
        (self.root / lib.PREFIX / ".env").write_bytes(b"do-not-package")
        self.assertEqual(first, package_script.package(self.commit))
        self.assertEqual(lib.archive_files(first)[lib.PREFIX + lib.FILES[0]], b"committed\n")

    def test_crlf_in_committed_blob_is_rejected(self):
        (self.root / lib.PREFIX / lib.FILES[0]).write_bytes(b"bad\r\n")
        with self.assertRaises(ValueError): package_script.package(self.save())

    def test_git_symlink_is_rejected(self):
        path = lib.PREFIX + lib.FILES[0]
        self.git("update-index", "--cacheinfo", f"120000,{self.git('rev-parse', self.commit + ':' + path)},{path}")
        self.git("commit", "-qm", "symlink")
        with self.assertRaises(ValueError): package_script.package(self.git("rev-parse", "HEAD"))

    def test_migration_snapshot_is_independent_of_images(self):
        before = lib.migration_snapshot(self.commit)
        path = self.root / "infra/database/mock/migration/V1__example.sql"
        path.parent.mkdir(parents=True)
        path.write_bytes(b"SELECT 1;\n")
        after = lib.migration_snapshot(self.save())
        self.assertNotEqual(before["fingerprint"], after["fingerprint"])
        self.assertEqual(len(after["files"]), 1)

    def test_migration_readme_does_not_change_database_fingerprint(self):
        before = lib.migration_snapshot(self.commit)
        path = self.root / "backend/src/main/resources/db/README.md"
        path.parent.mkdir(parents=True)
        path.write_text("documentation", encoding="utf-8")
        self.assertEqual(before['fingerprint'], lib.migration_snapshot(self.save())['fingerprint'])


class FakeAWS:
    """Small stateful AWS model: CAS writes, targets, ASG and SSM invocations."""
    def __init__(self):
        self.objects = {}
        self.sequence = 0
        self.nodes = {"i-a": A, "i-b": A}
        self.health = {node: "healthy" for node in self.nodes}
        self.suspended = []
        self.commands = {}
        self.applied = []
        self.fail_node = None
        self.fail_send = False
        self.commit_response_lost = False
        self.commit_conflict = False
        self.failed_once = False
        self.seed("state/current.json", lib.canonical(manifest()))
        candidate = manifest(B, "CANDIDATE")
        candidate["previous_success"] = {"release_sha": A, "etag": self.objects['state/current.json'][1]['ETag'],
                                         "version_id": self.objects['state/current.json'][1]['VersionId']}
        candidate["database"] = {"migration_required": False, "automatic_rollback_compatible": True,
                                 "snapshot": {"flyway_checksums": {}}}
        candidate["github"] = {"run_id": "100"}
        self.candidate = candidate
        self.seed(f"releases/{B}/release.json", lib.canonical(candidate))
        for commit in (A, B): self.seed(f"releases/{commit}/deployment.tar.gz", b"archive", "artifact-v1")

    def seed(self, key, value, version=None):
        self.sequence += 1
        meta = {"ETag": f'"e{self.sequence}"', "VersionId": version or f"v{self.sequence}"}
        self.objects[key] = (value, meta)
        self.objects[(key, meta["VersionId"])] = (value, meta)
        return meta

    def get(self, key, version=None): return copy.deepcopy(self.objects[(key, version) if version else key])

    def optional(self, key):
        if key not in self.objects: return None, None
        data, meta = self.get(key)
        return json.loads(data), meta

    def put(self, key, data, etag=None, create=False, **_):
        if create and key in self.objects or not create and self.objects[key][1]["ETag"] != etag:
            raise lib.AwsError("s3api", "put-object", "PreconditionFailed")
        if key == "state/current.json" and self.commit_conflict:
            self.commit_conflict = False
            raise lib.AwsError("s3api", "put-object", "PreconditionFailed")
        meta = self.seed(key, data)
        if key == "state/current.json" and self.commit_response_lost:
            self.commit_response_lost = False
            raise TimeoutError("Response lost after successful write")
        return meta

    def aws(self, service, operation, *args):
        def arg(name): return args[args.index(name) + 1]
        if operation == "describe-auto-scaling-groups":
            return {"AutoScalingGroups": [{"MinSize": 2, "DesiredCapacity": 2, "MaxSize": 2,
                    "TargetGroupARNs": ["tg"], "SuspendedProcesses": [{"ProcessName": p} for p in self.suspended],
                    "Instances": [{"InstanceId": node, "LifecycleState": "InService", "HealthStatus": "Healthy"} for node in self.nodes]}]}
        if operation == "describe-target-health":
            return {"TargetHealthDescriptions": [{"Target": {"Id": node}, "TargetHealth": {"State": state}} for node, state in self.health.items()]}
        if operation in ("suspend-processes", "resume-processes"):
            self.suspended = list(deploy.PROCESSES) if operation == "suspend-processes" else []
            return {}
        if operation in ("register-targets", "deregister-targets"):
            node = arg("--targets").split(",")[0].split("=")[1]
            if operation == "register-targets": self.health[node] = "healthy"
            else: self.health.pop(node, None)
            return {}
        if operation == "send-command":
            if self.fail_send:
                self.fail_send = False
                raise TimeoutError("Uncertain SendCommand response")
            node = arg("--instance-ids")
            parameters = json.loads(arg("--parameters"))
            mode = parameters["Mode"][0]
            release = json.loads(self.get(parameters["ManifestKey"][0], parameters["ManifestVersion"][0])[0])
            status = "Success"
            if mode == "apply":
                self.applied.append((node, release["release_sha"]))
                self.nodes[node] = release["release_sha"]
                if node == self.fail_node and not self.failed_once:
                    self.failed_once = True
                    status = "Failed"
            if mode == "inspect" and self.nodes[node] != release["release_sha"]:
                status = "Failed"
            report = {"images": {name: {"container_id": node + name, "image_id": release["release_sha"],
                                        "tag": release["images"][name]["tag"]} for name in lib.SERVICES}}
            if mode == "inspect-db": report = {"backend": ["DB_CONNECTED"], "mock-finance": ["DB_CONNECTED", "MOCK_HTTP_DB_CONNECTED"]}
            command_id = f"command-{len(self.commands) + 1}"
            self.commands[command_id] = {"Status": status, "StandardOutputContent": "CMM_RESULT=" + json.dumps(report)}
            return {"Command": {"CommandId": command_id}}
        if operation == "get-command-invocation": return self.commands[arg("--command-id")]
        if operation == "cancel-command":
            self.commands[arg("--command-id")]["Status"] = "Cancelled"
            return {}
        raise AssertionError((service, operation, args))


class RollingDeploymentTest(unittest.TestCase):
    def setUp(self):
        self.fake = FakeAWS()
        self.temp = tempfile.TemporaryDirectory()
        self.addCleanup(self.temp.cleanup)
        for name, value in (("aws", self.fake.aws), ("get_object", self.fake.get),
                            ("get_optional", self.fake.optional), ("put_object", self.fake.put),
                            ("image_digest", lambda *_: DIGEST), ("smoke", lambda: {"/api/health": 200})):
            patcher = patch.object(deploy, name, value)
            patcher.start()
            self.addCleanup(patcher.stop)
        env = patch.dict(os.environ, GITHUB_RUN_ID="100", GITHUB_SHA=B)
        env.start()
        self.addCleanup(env.stop)
        self.controller = deploy.Controller(self.temp.name, "1")

    def pending(self): return self.fake.optional("state/pending.json")[0]

    def test_success_commits_after_both_nodes_and_restores_processes(self):
        self.controller.deploy(self.fake.candidate)
        self.assertEqual(self.fake.applied, [("i-a", B), ("i-b", B)])
        self.assertEqual(self.fake.optional("state/current.json")[0]["status"], "SUCCEEDED")
        self.assertEqual(self.fake.optional("state/current.json")[0]["release_sha"], B)
        self.assertFalse(self.pending()["active"])
        self.assertEqual(self.fake.suspended, [])
        self.assertEqual(self.fake.health, {"i-a": "healthy", "i-b": "healthy"})
        self.assertEqual(self.pending()["instances_before"], self.pending()["instances_after"])

    def test_first_node_failure_rolls_back_and_preserves_current(self):
        self.fake.fail_node = "i-a"
        with self.assertRaises(RuntimeError): self.controller.deploy(self.fake.candidate)
        self.assertEqual(set(self.fake.nodes.values()), {A})
        self.assertEqual(self.pending()["status"], "ROLLED_BACK")
        self.assertEqual(self.fake.optional("state/current.json")[0]["release_sha"], A)
        self.assertEqual(self.fake.suspended, [])

    def test_second_node_failure_restores_failed_node_before_healthy_peer(self):
        self.fake.fail_node = "i-b"
        with self.assertRaises(RuntimeError): self.controller.deploy(self.fake.candidate)
        self.assertEqual(self.fake.applied, [("i-a", B), ("i-b", B), ("i-b", A), ("i-a", A)])
        self.assertEqual(set(self.fake.nodes.values()), {A})
        self.assertFalse(self.pending()["active"])

    def test_lost_commit_response_reconciles_success_without_rollback(self):
        self.fake.commit_response_lost = True
        self.controller.deploy(self.fake.candidate)
        self.assertEqual(self.pending()["status"], "SUCCEEDED")
        self.assertEqual(self.fake.applied, [("i-a", B), ("i-b", B)])

    def test_current_cas_failure_rolls_back(self):
        self.fake.commit_conflict = True
        with self.assertRaises(lib.AwsError): self.controller.deploy(self.fake.candidate)
        self.assertEqual(set(self.fake.nodes.values()), {A})
        self.assertEqual(self.pending()["status"], "ROLLED_BACK")

    def test_stale_plan_never_locks_or_mutates_servers(self):
        self.fake.seed("state/current.json", lib.canonical(manifest()))
        with self.assertRaises(RuntimeError): self.controller.deploy(self.fake.candidate)
        self.assertNotIn("state/pending.json", self.fake.objects)
        self.assertEqual(self.fake.applied, [])

    def test_existing_pending_lock_is_not_stolen(self):
        self.fake.seed("state/pending.json", b'{"active":true}')
        with self.assertRaises(RuntimeError): self.controller.deploy(self.fake.candidate)
        self.assertEqual(self.fake.applied, [])

    def test_preexisting_suspension_is_preserved(self):
        self.fake.suspended = ["HealthCheck"]
        with self.assertRaises(RuntimeError): self.controller.deploy(self.fake.candidate)
        self.assertEqual(self.fake.suspended, ["HealthCheck"])

    def test_unhealthy_peer_blocks_acquisition(self):
        self.fake.health["i-b"] = "unhealthy"
        with self.assertRaises(RuntimeError): self.controller.deploy(self.fake.candidate)
        self.assertEqual(self.fake.applied, [])

    def test_digest_mismatch_stops_before_lock(self):
        with patch.object(deploy, "image_digest", return_value="sha256:" + "f" * 64):
            with self.assertRaises(RuntimeError): self.controller.deploy(self.fake.candidate)
        self.assertNotIn("state/pending.json", self.fake.objects)

    def test_checksum_mismatch_stops_before_lock(self):
        self.fake.seed(f"releases/{B}/deployment.tar.gz", b"tampered", "artifact-v1")
        with self.assertRaises(RuntimeError): self.controller.deploy(self.fake.candidate)
        self.assertEqual(self.fake.applied, [])

    def test_database_gate_stops_before_lock(self):
        candidate = copy.deepcopy(self.fake.candidate)
        candidate["database"]["migration_required"] = True
        with self.assertRaises(ValueError): self.controller.deploy(candidate)
        self.assertNotIn("state/pending.json", self.fake.objects)

    def test_uncertain_ssm_submission_retains_active_journal(self):
        self.fake.fail_send = True
        with self.assertRaises(TimeoutError): self.controller.deploy(self.fake.candidate)
        self.assertEqual(self.pending()["status"], "RECOVERY_REQUIRED")
        self.assertTrue(self.pending()["active"])
        self.assertEqual(self.fake.suspended, [])

    def test_no_healthy_peer_prevents_drain(self):
        self.controller.acquire(manifest(), self.fake.get("state/current.json")[1], self.fake.candidate,
                                {"key": "unused", "version_id": "unused"}, deploy.inventory())
        self.fake.health = {"i-a": "healthy"}
        with self.assertRaises(RuntimeError): self.controller.roll_node("i-a", {}, "DEPLOYING")
        self.assertEqual(self.fake.health, {"i-a": "healthy"})

    def test_recovery_does_not_steal_live_workflow(self):
        self.controller.acquire(manifest(), self.fake.get("state/current.json")[1], self.fake.candidate,
                                {"key": "unused", "version_id": "unused"}, deploy.inventory())
        controller = deploy.Controller(self.temp.name, "1")
        with patch.object(deploy, "owner_completed", return_value=False):
            with self.assertRaises(RuntimeError): controller.recover()

    def test_invalid_document_version(self):
        for value in ("", "$LATEST", "0", "x"):
            with self.subTest(value=value), self.assertRaises(ValueError): deploy.Controller(self.temp.name, value)

    def test_external_smoke_failure_resolves_mixed_versions(self):
        with patch.object(deploy, "smoke", side_effect=[RuntimeError("smoke failed"), {}]):
            with self.assertRaises(RuntimeError): self.controller.deploy(self.fake.candidate)
        self.assertEqual(set(self.fake.nodes.values()), {A})
        self.assertEqual(self.pending()["status"], "ROLLED_BACK")

    def test_membership_change_prevents_success_and_keeps_recovery_record(self):
        original = self.controller.same_fleet
        calls = []
        def changed():
            calls.append(True)
            if len(calls) == 3:
                self.fake.nodes['i-c'] = self.fake.nodes.pop('i-b')
                self.fake.health['i-c'] = self.fake.health.pop('i-b')
            return original()
        with patch.object(self.controller, "same_fleet", side_effect=changed):
            with self.assertRaises(RuntimeError): self.controller.deploy(self.fake.candidate)
        self.assertEqual(self.fake.optional("state/current.json")[0]["release_sha"], A)
        self.assertEqual(set(self.fake.nodes.values()), {A})
        self.assertEqual(self.pending()["status"], "ROLLED_BACK")

    def test_cancelled_ssm_causes_rollback(self):
        original = self.fake.aws
        cancelled = []
        def aws(*args):
            result = original(*args)
            if args[1] == "send-command" and self.fake.applied and not cancelled:
                cancelled.append(True)
                self.fake.commands[result['Command']['CommandId']]['Status'] = 'Cancelled'
            return result
        with patch.object(deploy, "aws", side_effect=aws):
            with self.assertRaises(RuntimeError): self.controller.deploy(self.fake.candidate)
        self.assertEqual(self.pending()["status"], "ROLLED_BACK")
        self.assertEqual(set(self.fake.nodes.values()), {A})

    def test_interrupted_workflow_recovery_uses_previous_version(self):
        previous, previous_meta = self.fake.optional("state/current.json")
        key = f"releases/{B}/release.json"
        self.controller.acquire(previous, previous_meta, self.fake.candidate,
                                {"key": key, "version_id": self.fake.get(key)[1]['VersionId']}, deploy.inventory())
        self.controller.process_control()
        self.controller.roll_node('i-a', self.controller.journal['candidate_ref'], 'DEPLOYING')
        recovered = deploy.Controller(self.temp.name, "99")
        with patch.object(deploy, "owner_completed", return_value=True): recovered.recover()
        self.assertEqual(recovered.document_version, "1")
        self.assertEqual(set(self.fake.nodes.values()), {A})
        self.assertEqual(self.pending()["status"], "ROLLED_BACK")
        self.assertEqual(self.fake.suspended, [])


if __name__ == "__main__":
    unittest.main()
