"""Actual Docker reconciliation with disposable fixtures; never contacts AWS.

Production compose topology/env guards are retained. Ports/host TLS mounts are
removed and services run sleep using synthetic local images. This proves Compose
selection/rollback, not production health, secrets, TLS or SSM behavior.
"""
import argparse
import copy
import hashlib
import json
import os
import subprocess
import tempfile
import uuid
from pathlib import Path


def run(args):
    result = subprocess.run(args, capture_output=True, text=True, encoding="utf-8", timeout=300)
    if result.returncode:
        raise RuntimeError(f"Fixture command failed: {' '.join(args[:3])}\n{result.stderr[:1500]}")
    return result.stdout


def main(output):
    token = uuid.uuid4().hex[:12]
    project = f"cmm-cd-fixture-{token}"
    registry = "000000000000.dkr.ecr.ap-northeast-2.amazonaws.com"
    old, new = [hashlib.sha1((token + suffix).encode()).hexdigest() for suffix in ("old", "new")]
    services = ("backend", "frontend", "mock-finance")
    aliases = []
    fixture = f"{project}:changed"
    with tempfile.TemporaryDirectory(prefix="cmm-compose-") as directory:
        root = Path(directory)
        config_path = root / "compose.json"
        env_path = root / "release.env"
        secret_path = root / "fixture.env"
        secret_path.write_text("CMM_SYNTHETIC_DATA=true\n", encoding="ascii")
        env_path.write_text(f"ECR_REGISTRY={registry}\nIMAGE_TAG={old}\n", encoding="ascii")
        source = Path(__file__).resolve().parents[1] / "deploy/compose.aws.yml"
        config = json.loads(run(["docker", "compose", "--env-file", str(env_path), "-p", project,
                                 "-f", str(source), "config", "--no-env-resolution", "--format", "json"]))
        for service in services:
            config["services"][service].pop("volumes", None)
            config["services"][service].pop("ports", None)
            config["services"][service].pop("expose", None)
            config["services"][service]["command"] = ["sleep", "infinity"]
            if "env_file" in config["services"][service]:
                config["services"][service]["env_file"] = [{"path": str(secret_path), "format": "raw"}]
        for network in config["networks"].values():
            network.pop("name", None)
        base = copy.deepcopy(config)
        compose = ["docker", "compose", "--env-file", str(env_path), "-p", project, "-f", str(config_path)]

        def up():
            config_path.write_text(json.dumps(config), encoding="utf-8")
            run(compose + ["up", "-d", "--no-build", "--pull", "never"])

        def inspect():
            rows = {}
            for service in services:
                cid = run(compose + ["ps", "-q", service]).strip()
                item = json.loads(run(["docker", "inspect", cid]))[0]
                assert item["State"]["Status"] == "running"
                rows[service] = {"container_id": cid, "image_id": item["Image"], "image": item["Config"]["Image"]}
            return rows

        report = {"scope": "isolated Docker Compose fixtures; no AWS/production secrets", "checks": {}}
        try:
            run(["docker", "pull", "alpine:3.21"])
            (root / "Dockerfile").write_text("FROM alpine:3.21\nLABEL cmm.fixture.changed=true\n", encoding="ascii")
            run(["docker", "build", "-t", fixture, str(root)])
            for service in services:
                for tag, source_image in ((old, "alpine:3.21"), (new, fixture)):
                    alias = f"{registry}/cmm-prod-{service}:{tag}"
                    run(["docker", "tag", source_image, alias])
                    aliases.append(alias)
            up()
            report["baseline"] = inspect()
            up()
            report["same_version"] = inspect()
            assert report["baseline"] == report["same_version"]
            report["checks"]["same_version_preserves_all_containers"] = True
            config["services"]["frontend"]["image"] = f"{registry}/cmm-prod-frontend:{new}"
            up()
            report["frontend_only"] = inspect()
            for service in ("backend", "mock-finance"):
                assert report["baseline"][service] == report["frontend_only"][service]
            assert report["baseline"]["frontend"]["container_id"] != report["frontend_only"]["frontend"]["container_id"]
            assert report["baseline"]["frontend"]["image_id"] != report["frontend_only"]["frontend"]["image_id"]
            report["checks"]["frontend_only_preserves_backend_and_mock"] = True
            for service in ("backend", "mock-finance"):
                config["services"][service]["image"] = f"{registry}/cmm-prod-{service}:{new}"
            up()
            report["backend_and_mock"] = inspect()
            assert report["backend_and_mock"]["frontend"] == report["frontend_only"]["frontend"]
            for service in ("backend", "mock-finance"):
                assert report["backend_and_mock"][service]["container_id"] != report["frontend_only"][service]["container_id"]
            report["checks"]["backend_and_mock_change_independently_of_frontend"] = True
            config = base
            up()
            report["rollback"] = inspect()
            for service in services:
                assert report["rollback"][service]["image"] == report["baseline"][service]["image"]
                assert report["rollback"][service]["image_id"] == report["baseline"][service]["image_id"]
            report["checks"]["rollback_restores_all_previous_images"] = True
            env = run(["docker", "inspect", "--format", "{{json .Config.Env}}", report["rollback"]["backend"]["container_id"]])
            values = dict(value.split("=", 1) for value in json.loads(env))
            assert all(values[key] == "false" for key in ("SPRING_FLYWAY_ENABLED", "DEMO_DATA_INITIALIZE",
                                                          "DEMO_LEGACY_FIXTURES_ENABLED", "DEMO_PASSWORD_INITIALIZE"))
            report["checks"]["initialization_flags_remain_disabled"] = True
        finally:
            if config_path.exists():
                run(compose + ["down", "--volumes", "--remove-orphans"])
            for alias in aliases:
                run(["docker", "image", "rm", alias])
            result = subprocess.run(["docker", "image", "rm", fixture], capture_output=True)
            # A fixture build may have failed before producing its image.
            if result.returncode and aliases:
                raise RuntimeError("Fixture image cleanup failed")
        report["fixture_project_removed"] = True
        Path(output).write_text(json.dumps(report, indent=2) + "\n", encoding="utf-8")
        print(json.dumps(report["checks"], indent=2))


if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    parser.add_argument("--output", required=True)
    main(parser.parse_args().output)
