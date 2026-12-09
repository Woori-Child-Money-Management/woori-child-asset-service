#!/usr/bin/env python3

import argparse
import json
import re
import subprocess
from pathlib import Path


SERVICES = ("backend", "frontend", "mock-finance")

DEPLOY_PREFIX = "infra/aws/deploy/"

SHARED_BACKEND_FILES = {
    "backend/gradlew",
    "backend/gradlew.bat",
    "backend/build.gradle",
    "backend/settings.gradle",
    "backend/gradle.properties",
    "backend/.dockerignore",
}


def git(*args):
    return subprocess.check_output(
        ["git", *args],
        stderr=subprocess.PIPE,
    )


def validate_sha(value):
    if not isinstance(value, str):
        raise ValueError("Commit SHA must be a string")

    if not re.fullmatch(r"[a-f0-9]{40}", value):
        raise ValueError(f"Invalid commit SHA: {value}")

    return value


def commit_exists(sha):
    result = subprocess.run(
        ["git", "cat-file", "-e", f"{sha}^{{commit}}"],
        stdout=subprocess.DEVNULL,
        stderr=subprocess.DEVNULL,
    )

    return result.returncode == 0


def changed_files(base_sha, target_sha):
    base_sha = validate_sha(base_sha)
    target_sha = validate_sha(target_sha)

    if not commit_exists(base_sha):
        raise RuntimeError(
            f"Base commit not found: {base_sha}"
        )

    output = git(
        "diff",
        "--no-renames",
        "--name-only",
        "-z",
        base_sha,
        target_sha,
        "--",
    )

    return [
        path.decode("utf-8")
        for path in output.split(b"\0")
        if path
    ]


def affects_shared_backend(path):
    return (
        path in SHARED_BACKEND_FILES
        or path.startswith("backend/src/main/")
        or path.startswith("backend/gradle/")
    )


def affects_service(service, path):
    if is_readme(path):
        return False
    if service == "backend":
        return (
            affects_shared_backend(path)
            or path == "backend/Dockerfile"
            or path == "backend/Dockerfile.dockerignore"
        )

    if service == "mock-finance":
        return (
            affects_shared_backend(path)
            or path == "backend/Dockerfile.mock"
            or path == "backend/Dockerfile.mock.dockerignore"
        )

    if service == "frontend":
        return (
            path.startswith("frontend/")
            or path == DEPLOY_PREFIX + "Dockerfile.frontend"
            or path == DEPLOY_PREFIX + "nginx.conf"
            or path == DEPLOY_PREFIX + "Dockerfile.frontend.dockerignore"
            or path == DEPLOY_PREFIX + ".dockerignore"
        )

    raise ValueError(f"Unknown service: {service}")


def is_readme(path):
    return path.rsplit("/", 1)[-1].lower() == "readme.md"


def main():
    parser = argparse.ArgumentParser()

    parser.add_argument(
        "--manifest",
        required=True,
    )

    parser.add_argument(
        "--target",
        default="HEAD",
    )

    parser.add_argument(
        "--output",
        required=True,
    )

    args = parser.parse_args()

    manifest = json.loads(
        Path(args.manifest).read_text(
            encoding="utf-8"
        )
    )

    if manifest.get("schema_version") != 1:
        raise ValueError("Unsupported manifest schema")

    if manifest.get("status") != "SUCCEEDED":
        raise ValueError("Current release is not successful")

    if manifest.get("environment") != "prod":
        raise ValueError("Invalid deployment environment")

    target_sha = git(
        "rev-parse",
        "--verify",
        f"{args.target}^{{commit}}",
    ).decode().strip()

    validate_sha(target_sha)

    result = {
        "target_sha": target_sha,
        "previous_release_sha": manifest["release_sha"],
        "services": {},
    }

    # Compare each service with its own image build commit.

    for service in SERVICES:

        base_sha = validate_sha(
            manifest["images"][service]["tag"]
        )

        files = changed_files(
            base_sha,
            target_sha,
        )

        matched = sorted(
            path
            for path in files
            if affects_service(service, path)
        )

        needs_build = bool(matched)

        result["services"][service] = {
            "build": needs_build,
            "previous_tag": base_sha,
            "target_tag": (
                target_sha
                if needs_build
                else base_sha
            ),
            "changed_files": matched,
        }

    # Deployment artifact changes are independent
    # from application image changes.

    artifact_base = validate_sha(
        manifest["release_sha"]
    )

    artifact_files = changed_files(
        artifact_base,
        target_sha,
    )

    deployment_changes = sorted(
        path
        for path in artifact_files
        if path.startswith(DEPLOY_PREFIX) and not is_readme(path)
    )

    result["artifact_changed"] = bool(
        deployment_changes
    )

    result["deployment_changed_files"] = (
        deployment_changes
    )

    # Database changes must be reviewed before deployment.

    migration_paths = set()

    for service in ("backend", "mock-finance"):
        base_sha = manifest["images"][service]["tag"]

        for path in changed_files(
            base_sha,
            target_sha,
        ):
            if not is_readme(path) and (
                path.startswith(
                    "backend/src/main/resources/db/"
                )
                or path.startswith(
                    "infra/database/mock/"
                )
            ):
                migration_paths.add(path)

    result["migration_review_required"] = bool(
        migration_paths
    )

    result["migration_changed_files"] = sorted(
        migration_paths
    )

    result["deployment_required"] = (
        result["artifact_changed"]
        or result["migration_review_required"]
        or any(
            service["build"]
            for service in result["services"].values()
        )
    )

    output = json.dumps(
        result,
        indent=2,
        ensure_ascii=False,
    )

    Path(args.output).write_text(
        output + "\n",
        encoding="utf-8",
    )

    print(output)


if __name__ == "__main__":
    main()
