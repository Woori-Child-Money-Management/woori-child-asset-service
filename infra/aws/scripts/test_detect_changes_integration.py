import json
import subprocess
import sys
import tempfile
import unittest
from pathlib import Path


SCRIPT = (
    Path(__file__).resolve().parent
    / "detect-changes.py"
)


class DetectChangesIntegrationTest(unittest.TestCase):

    def setUp(self):
        self.temp = tempfile.TemporaryDirectory()
        self.addCleanup(self.temp.cleanup)

        self.root = Path(self.temp.name)
        self.repo = self.root / "repository"
        self.repo.mkdir()

        self.git("init", "--quiet")
        self.git("config", "user.name", "CI Test")
        self.git("config", "user.email", "ci@example.test")
        self.git("config", "commit.gpgsign", "false")

        self.write("README.md", "baseline")
        self.write("frontend/src/App.tsx", "baseline")
        self.write(
            "backend/src/main/java/Example.java",
            "baseline",
        )
        self.write(
            "infra/aws/deploy/compose.aws.yml",
            "baseline",
        )

        self.base_sha = self.commit("baseline")

        self.manifest = {
            "schema_version": 1,
            "status": "SUCCEEDED",
            "environment": "prod",
            "release_sha": self.base_sha,
            "images": {
                service: {"tag": self.base_sha}
                for service in (
                    "backend",
                    "frontend",
                    "mock-finance",
                )
            },
        }

        self.manifest_path = self.root / "current.json"
        self.output_path = self.root / "changes.json"

    def git(self, *args):
        return subprocess.check_output(
            ["git", *args],
            cwd=self.repo,
            stderr=subprocess.PIPE,
            text=True,
        ).strip()

    def write(self, path, content):
        file = self.repo / path
        file.parent.mkdir(parents=True, exist_ok=True)
        file.write_text(content, encoding="utf-8")

    def commit(self, message):
        self.git("add", "-A")
        self.git("commit", "--quiet", "-m", message)
        return self.git("rev-parse", "HEAD")

    def detect(self, expect_success=True):

        self.manifest_path.write_text(
            json.dumps(self.manifest),
            encoding="utf-8",
        )

        result = subprocess.run(
            [
                sys.executable,
                str(SCRIPT),
                "--manifest",
                str(self.manifest_path),
                "--target",
                "HEAD",
                "--output",
                str(self.output_path),
            ],
            cwd=self.repo,
            capture_output=True,
            text=True,
            encoding="utf-8",
        )

        if not expect_success:
            self.assertNotEqual(result.returncode, 0)
            return None

        self.assertEqual(
            result.returncode,
            0,
            result.stderr,
        )

        return json.loads(
            self.output_path.read_text(encoding="utf-8")
        )

    def assert_builds(self, result, expected):
        actual = {
            name
            for name, service
            in result["services"].items()
            if service["build"]
        }

        self.assertEqual(actual, set(expected))

    def test_no_changes(self):
        result = self.detect()

        self.assert_builds(result, [])
        self.assertFalse(result["deployment_required"])

    def test_frontend_only(self):
        self.write("frontend/src/App.tsx", "updated")
        target = self.commit("frontend update")

        result = self.detect()

        self.assert_builds(result, ["frontend"])
        self.assertTrue(result["deployment_required"])

        self.assertEqual(
            result["services"]["frontend"]["target_tag"],
            target,
        )

        self.assertEqual(
            result["services"]["backend"]["target_tag"],
            self.base_sha,
        )

    def test_backend_shared_source(self):
        self.write(
            "backend/src/main/java/Example.java",
            "updated",
        )
        self.commit("backend update")

        result = self.detect()

        self.assert_builds(
            result,
            ["backend", "mock-finance"],
        )
        self.assertTrue(result["deployment_required"])

    def test_deployment_artifact_only(self):
        self.write(
            "infra/aws/deploy/compose.aws.yml",
            "updated",
        )
        self.commit("compose update")

        result = self.detect()

        self.assert_builds(result, [])
        self.assertTrue(result["artifact_changed"])
        self.assertTrue(result["deployment_required"])

    def test_readme_only(self):
        self.write("README.md", "updated")
        self.commit("documentation update")

        result = self.detect()

        self.assert_builds(result, [])
        self.assertFalse(result["deployment_required"])

    def test_deleted_frontend_file(self):
        (self.repo / "frontend/src/App.tsx").unlink()
        self.commit("delete frontend file")

        result = self.detect()

        self.assert_builds(result, ["frontend"])
        self.assertTrue(result["deployment_required"])

    def test_readmes_inside_build_deploy_and_migration_contexts(self):
        for path in ("frontend/README.md", "backend/src/main/resources/db/README.md", "infra/aws/deploy/README.md"):
            self.write(path, "documentation only")
        self.commit("context documentation")
        result = self.detect()
        self.assert_builds(result, [])
        self.assertFalse(result["artifact_changed"])
        self.assertFalse(result["migration_review_required"])
        self.assertFalse(result["deployment_required"])

    def test_multiple_commits_since_release(self):
        self.write("frontend/src/App.tsx", "updated")
        self.commit("frontend update")

        self.write("README.md", "updated")
        self.commit("documentation update")

        result = self.detect()

        self.assert_builds(result, ["frontend"])

    def test_migration_change(self):
        self.write(
            "backend/src/main/resources/"
            "db/migration/V12__example.sql",
            "SELECT 1;",
        )
        self.commit("migration update")

        result = self.detect()

        self.assert_builds(
            result,
            ["backend", "mock-finance"],
        )
        self.assertTrue(
            result["migration_review_required"]
        )
        self.assertTrue(result["deployment_required"])

    def test_independent_service_versions(self):
        self.write("frontend/src/App.tsx", "updated")
        frontend_sha = self.commit("frontend release")

        self.manifest["images"]["frontend"]["tag"] = (
            frontend_sha
        )

        self.write(
            "backend/src/main/java/Example.java",
            "updated",
        )
        self.commit("backend update")

        result = self.detect()

        self.assert_builds(
            result,
            ["backend", "mock-finance"],
        )

        self.assertEqual(
            result["services"]["frontend"]["target_tag"],
            frontend_sha,
        )

    def test_missing_base_commit(self):
        self.manifest["images"]["backend"]["tag"] = (
            "f" * 40
        )

        self.detect(expect_success=False)

    def test_failed_release_manifest(self):
        self.manifest["status"] = "FAILED"

        self.detect(expect_success=False)


if __name__ == "__main__":
    unittest.main()
