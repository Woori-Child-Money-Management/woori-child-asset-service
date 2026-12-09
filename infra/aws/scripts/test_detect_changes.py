import importlib.util
import unittest
from pathlib import Path


SCRIPT_PATH = (
    Path(__file__).resolve().parent
    / "detect-changes.py"
)

spec = importlib.util.spec_from_file_location(
    "detect_changes",
    SCRIPT_PATH,
)

module = importlib.util.module_from_spec(spec)
spec.loader.exec_module(module)


class DetectChangesTest(unittest.TestCase):

    def assert_affected_services(self, paths, expected):

        actual = {
            service
            for service in module.SERVICES
            if any(
                module.affects_service(service, path)
                for path in paths
            )
        }

        self.assertEqual(actual, set(expected))

    def test_no_changes(self):
        self.assert_affected_services([], [])

    def test_frontend_only(self):
        self.assert_affected_services(
            ["frontend/src/App.tsx"],
            ["frontend"],
        )

    def test_backend_java(self):
        self.assert_affected_services(
            ["backend/src/main/java/Example.java"],
            ["backend", "mock-finance"],
        )

    def test_mock_finance_java(self):
        self.assert_affected_services(
            [
                "backend/src/main/java/"
                "com/woori/mockmydata/MockMyDataServer.java"
            ],
            ["backend", "mock-finance"],
        )

    def test_gradle_configuration(self):
        self.assert_affected_services(
            ["backend/build.gradle"],
            ["backend", "mock-finance"],
        )

    def test_gradle_wrapper(self):
        self.assert_affected_services(
            ["backend/gradle/wrapper/gradle-wrapper.properties"],
            ["backend", "mock-finance"],
        )

    def test_backend_dockerfile(self):
        self.assert_affected_services(
            ["backend/Dockerfile"],
            ["backend"],
        )

    def test_mock_dockerfile(self):
        self.assert_affected_services(
            ["backend/Dockerfile.mock"],
            ["mock-finance"],
        )

    def test_frontend_dockerfile(self):
        self.assert_affected_services(
            ["infra/aws/deploy/Dockerfile.frontend"],
            ["frontend"],
        )

    def test_nginx_configuration(self):
        self.assert_affected_services(
            ["infra/aws/deploy/nginx.conf"],
            ["frontend"],
        )

    def test_frontend_named_context_ignore(self):
        self.assert_affected_services(
            ["infra/aws/deploy/.dockerignore"], ["frontend"])

    def test_compose_configuration(self):
        self.assert_affected_services(
            ["infra/aws/deploy/compose.aws.yml"],
            [],
        )

    def test_deployment_script(self):
        self.assert_affected_services(
            ["infra/aws/deploy/deploy-app.sh"],
            [],
        )

    def test_database_migration(self):
        self.assert_affected_services(
            [
                "backend/src/main/resources/"
                "db/migration/V12__example.sql"
            ],
            ["backend", "mock-finance"],
        )

    def test_backend_test_code(self):
        self.assert_affected_services(
            ["backend/src/test/java/ExampleTest.java"],
            [],
        )

    def test_readme(self):
        self.assert_affected_services(
            ["README.md"],
            [],
        )

    def test_readme_in_service_and_named_contexts(self):
        self.assert_affected_services(
            ["frontend/README.md", "backend/README.md",
             "backend/src/main/resources/db/README.md", "infra/aws/deploy/README.md"], [])

    def test_terraform(self):
        self.assert_affected_services(
            ["infra/aws/terraform/prod/compute.tf"],
            [],
        )

    def test_backend_and_frontend(self):
        self.assert_affected_services(
            [
                "backend/src/main/java/Example.java",
                "frontend/src/App.tsx",
            ],
            ["backend", "frontend", "mock-finance"],
        )

    def test_valid_sha(self):
        sha = "a" * 40

        self.assertEqual(
            module.validate_sha(sha),
            sha,
        )

    def test_invalid_sha(self):
        invalid_values = [
            "",
            "abc",
            "a" * 39,
            "a" * 41,
            "z" * 40,
            None,
        ]

        for value in invalid_values:
            with self.subTest(value=value):
                with self.assertRaises(ValueError):
                    module.validate_sha(value)


if __name__ == "__main__":
    unittest.main()
