"""Exercise node validation with Docker/HTTP adapters replaced, including on Windows."""
import copy
import contextlib
import importlib.util
import json
import os
import sys
import tempfile
import types
import io
import unittest
from pathlib import Path
from unittest.mock import patch

sys.path.insert(0, str(Path(__file__).resolve().parents[1] / "deploy"))
from release_protocol import BUCKET, REGISTRY, SERVICES

spec = importlib.util.spec_from_file_location("release_runtime", Path(__file__).resolve().parents[1] / "deploy/release-runtime.py")
runtime = importlib.util.module_from_spec(spec)
try:
    import fcntl
    spec.loader.exec_module(runtime)
except ImportError:
    # Only import compatibility. These tests do not exercise OS flock or execute
    # Linux commands; CI/SSM retain real fcntl and deployment locks.
    with patch.dict(sys.modules, {"fcntl": types.ModuleType("fcntl")}):
        spec.loader.exec_module(runtime)


class NodeInspectTest(unittest.TestCase):
    def setUp(self):
        self.tag = "a" * 40
        self.digest = "sha256:" + "d" * 64
        self.manifest = {"images": {name: {"tag": self.tag, "digest": self.digest} for name in SERVICES}}
        self.container = {"State": {"Status": "running"}, "Image": "image-id",
                          "Config": {"Image": "", "Env": [
                              "SPRING_FLYWAY_ENABLED=false", "DEMO_DATA_INITIALIZE=false",
                              "DEMO_LEGACY_FIXTURES_ENABLED=false", "DEMO_PASSWORD_INITIALIZE=false",
                              "DB_PASSWORD=not-a-real-secret", "JWT_SECRET=synthetic-test-value"]}}
        self.image = {"Id": "image-id"}
        self.backend_bad_env = False

    def command(self, args):
        if args[:2] == ["docker", "inspect"]:
            item = copy.deepcopy(self.container)
            name = args[2].removeprefix("a" * 12)
            item["Config"]["Image"] = f"{REGISTRY}/cmm-prod-{name}:{self.tag}"
            if self.backend_bad_env:
                item["Config"]["Env"][0] = "SPRING_FLYWAY_ENABLED=true"
            return json.dumps([item]).encode()
        name = args[-1].split("/cmm-prod-")[1].split(":")[0]
        item = {**self.image, "RepoDigests": [f"{REGISTRY}/cmm-prod-{name}@{self.digest}"]}
        return json.dumps([item]).encode()

    def inspect(self):
        # Container IDs are validated hexadecimal; service lookup is tracked outside IDs.
        name_by_id = {str(index + 1) * 12: name for index, name in enumerate(SERVICES)}
        id_by_name = {value: key for key, value in name_by_id.items()}
        def command(args):
            if args[:2] == ["docker", "inspect"]:
                fake = list(args)
                fake[2] = "a" * 12 + name_by_id[args[2]]
                return self.command(fake)
            return self.command(args)
        with patch.object(runtime, "compose", side_effect=lambda *args: id_by_name[args[-1]].encode()), \
             patch.object(runtime, "command", side_effect=command), patch.object(runtime, "http_check", return_value={"/api/health": 200}):
            return runtime.inspect(self.manifest)

    def test_only_allowlisted_fields_leave_node(self):
        result = self.inspect()
        data = json.dumps(result)
        self.assertNotIn("DB_PASSWORD", data)
        self.assertNotIn("JWT_SECRET", data)
        self.assertNotIn("synthetic-test-value", data)
        self.assertTrue(result["initialization_disabled"])
        self.assertEqual(set(result["images"]), set(SERVICES))

    def test_runtime_initialization_guard(self):
        self.backend_bad_env = True
        with self.assertRaises(RuntimeError): self.inspect()

    def test_wrong_image_id_is_rejected(self):
        self.image["Id"] = "different"
        with self.assertRaises(RuntimeError): self.inspect()

    def test_wrong_digest_is_rejected(self):
        self.manifest["images"]["backend"]["digest"] = "sha256:" + "f" * 64
        with self.assertRaises(RuntimeError): self.inspect()

    def test_stopped_container_is_rejected(self):
        self.container["State"]["Status"] = "exited"
        with self.assertRaises(RuntimeError): self.inspect()

    @unittest.skipIf(os.name == "nt", "Linux flock is verified by release CI / isolated Linux container")
    def test_runtime_lock_is_inherited_by_deployment_child(self):
        with tempfile.NamedTemporaryFile() as lock:
            fcntl.flock(lock.fileno(), fcntl.LOCK_EX | fcntl.LOCK_NB)
            previous = runtime.LOCK_FD
            runtime.LOCK_FD = lock.fileno()
            try:
                program = ("import os,fcntl,sys; os.fstat(int(sys.argv[1])); "
                           "other=open(sys.argv[2]);\n"
                           "try: fcntl.flock(other, fcntl.LOCK_EX|fcntl.LOCK_NB); sys.exit(1)\n"
                           "except BlockingIOError: print('LOCK_HELD')")
                self.assertEqual(runtime.command([sys.executable, "-c", program, str(lock.fileno()), lock.name]).strip(), b"LOCK_HELD")
            finally:
                runtime.LOCK_FD = previous


@unittest.skipIf(os.name == "nt", "Bootstrap uses Linux root/flock; tested in isolated Linux and CI")
class BootstrapTest(unittest.TestCase):
    def manifest(self, commit, status="SUCCEEDED"):
        return {"schema_version": 1, "environment": "prod", "status": status,
                "release_sha": commit, "ecr_registry": REGISTRY,
                "images": {name: {"tag": commit, "digest": "sha256:" + "d" * 64} for name in SERVICES},
                "artifact": {"bucket": BUCKET, "key": f"releases/{commit}/deployment.tar.gz",
                             "version_id": "v1", "sha256": "f" * 64}}

    def invoke(self, downloads, apply):
        with tempfile.TemporaryDirectory() as directory:
            real_open = open
            previous = runtime.LOCK_FD
            try:
                with patch.object(sys, "argv", ["release-runtime.py", "bootstrap"]), \
                     patch.object(runtime.os, "geteuid", return_value=0), \
                     patch.object(runtime, "open", side_effect=lambda *_: real_open(Path(directory) / "lock", "w"), create=True), \
                     patch.object(runtime, "download", side_effect=downloads) as download, \
                     patch.object(runtime, "apply", side_effect=apply) as applied, \
                     contextlib.redirect_stdout(io.StringIO()):
                    runtime.main()
                    return download, applied
            finally:
                runtime.LOCK_FD = previous

    def test_bootstrap_tracks_success_change_during_install_and_never_reads_pending(self):
        old, new = self.manifest("a" * 40), self.manifest("b" * 40)
        download, applied = self.invoke([
            (json.dumps(old).encode(), {"ETag": "old"}), (b"", {"ETag": "new"}),
            (json.dumps(new).encode(), {"ETag": "new"}), (b"", {"ETag": "new"})], lambda _: {})
        self.assertEqual([call.args[0]["release_sha"] for call in applied.call_args_list], ["a" * 40, "b" * 40])
        self.assertTrue(all(call.args[0] == "state/current.json" for call in download.call_args_list))

    def test_uncommitted_candidate_cannot_bootstrap(self):
        value = self.manifest("a" * 40, status="CANDIDATE")
        with self.assertRaises(ValueError):
            self.invoke([(json.dumps(value).encode(), {"ETag": "candidate"})], lambda _: self.fail("Candidate was applied"))

    def test_repeated_current_changes_are_bounded(self):
        value = json.dumps(self.manifest("a" * 40)).encode()
        downloads = [(value, {"ETag": str(index)}) for index in range(6)]
        with self.assertRaises(RuntimeError): self.invoke(downloads, lambda _: {})


if __name__ == "__main__":
    unittest.main()
