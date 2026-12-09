"""Read-only planning, then selective builds and immutable release uploads."""
import argparse
import importlib.util
import json
import os
from pathlib import Path
from release_lib import (
    ACCOUNT, BUCKET, REGISTRY, SERVICES, AwsError, aws, canonical, checksum,
    get_object, get_optional, git, image_digest, immutable_upload,
    migration_snapshot, run, sha, validate_manifest, write_json,
)


def load_script(filename):
    spec = importlib.util.spec_from_file_location(filename.replace("-", "_"), Path(__file__).with_name(filename))
    module = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(module)
    return module


def assert_context():
    if os.environ.get("GITHUB_REF") != "refs/heads/main" or os.environ.get("GITHUB_EVENT_NAME") != "workflow_dispatch":
        raise ValueError("AWS release builds require workflow_dispatch on main")
    if aws("sts", "get-caller-identity")["Account"] != ACCOUNT:
        raise ValueError("Unexpected AWS account")
    target = git("rev-parse", "HEAD").decode().strip()
    if target != os.environ.get("GITHUB_SHA"):
        raise ValueError("Checkout differs from workflow SHA")
    return sha(target)


def plan_release(directory, target):
    data, meta = get_object("state/current.json")
    previous = validate_manifest(json.loads(data), successful=True)
    write_json(directory / "previous.json", previous)
    write_json(directory / "previous-meta.json", {key: meta[key] for key in ("ETag", "VersionId")})
    run(["python", str(Path(__file__).with_name("detect-changes.py")),
         "--manifest", str(directory / "previous.json"), "--target", target,
         "--output", str(directory / "plan.json")])
    plan = json.loads((directory / "plan.json").read_text())
    before = previous.get("database", {}).get("snapshot") or migration_snapshot(previous["release_sha"])
    after = migration_snapshot(target)
    database = {"snapshot": after, "previous_fingerprint": before["fingerprint"],
                "migration_required": before["files"] != after["files"],
                "policy": "manual-reviewed-migration-only", "automatic_rollback_compatible": before["files"] == after["files"]}
    plan["migration_review_required"] = database["migration_required"]
    plan["deployment_required"] |= database["migration_required"]
    write_json(directory / "database.json", database)
    write_json(directory / "plan.json", plan)
    return plan


def build_image(service, target, previous_tag):
    try:
        return image_digest(service, target)  # Immutable SHA rerun: do not build/push twice.
    except AwsError as error:
        if error.code != "ImageNotFoundException":
            raise
    dockerfile = {"backend": "backend/Dockerfile", "mock-finance": "backend/Dockerfile.mock",
                  "frontend": "infra/aws/deploy/Dockerfile.frontend"}[service]
    context = "frontend" if service == "frontend" else "backend"
    args = ["docker", "buildx", "build", "--platform", "linux/amd64", "--provenance=false",
            "--cache-from", f"type=registry,ref={REGISTRY}/cmm-prod-{service}:{previous_tag}",
            "--cache-to", "type=inline", "--tag", f"{REGISTRY}/cmm-prod-{service}:{target}",
            "--file", dockerfile, "--push"]
    if service == "frontend":
        args += ["--build-context", "nginx_config=infra/aws/deploy",
                 "--build-arg", "VITE_AUTH_ENABLED=true", "--build-arg", "VITE_DEMO_ENABLED=true"]
    run(args + [context], timeout=1800)
    return image_digest(service, target)


def build_release(directory, target):
    read = lambda name: json.loads((directory / name).read_text(encoding="utf-8"))
    plan, previous, previous_meta = read("plan.json"), read("previous.json"), read("previous-meta.json")
    current, meta = get_object("state/current.json")
    if meta["ETag"] != previous_meta["ETag"] or json.loads(current) != previous:
        raise ValueError("Current release changed while CI ran; create a fresh plan")
    if plan["target_sha"] != target:
        raise ValueError("Wrong build plan SHA")
    if not plan["deployment_required"]:
        print("CMM_NO_CHANGES: build and deploy skipped")
        return
    if plan["migration_review_required"]:
        raise ValueError("DB changes require separately approved history/backup/compatibility review; automatic release stopped")
    images = {}
    password = run(["aws", "ecr", "get-login-password", "--region", "ap-northeast-2"])
    run(["docker", "login", "--username", "AWS", "--password-stdin", REGISTRY], input=password)
    try:
        for service in SERVICES:
            item = plan["services"][service]
            digest = (build_image(service, item["target_tag"], item["previous_tag"])
                      if item["build"] else image_digest(service, item["target_tag"]))
            if not item["build"] and digest != previous["images"][service]["digest"]:
                raise ValueError("Reused image digest differs from successful release")
            images[service] = {"tag": item["target_tag"], "digest": digest}
    finally:
        run(["docker", "logout", REGISTRY])
    package = load_script("package-release.py").package(target)
    key = f"releases/{target}/deployment.tar.gz"
    uploaded = immutable_upload(key, package, "application/gzip")
    artifact = {"bucket": BUCKET, "key": key, "version_id": uploaded["VersionId"], "sha256": checksum(package)}
    # Verify the stored, version-pinned bytes, not merely the upload response.
    stored, _ = get_object(key, artifact["version_id"])
    if checksum(stored) != artifact["sha256"]:
        raise ValueError("Uploaded artifact checksum mismatch")
    immutable_upload(key + ".sha256", (checksum(package) + "  deployment.tar.gz\n").encode(), "text/plain")
    candidate = load_script("create-release-manifest.py").create_candidate(
        plan, previous, previous_meta, images, artifact, read("database.json"), os.environ["GITHUB_RUN_ID"])
    release_key = f"releases/{target}/release.json"
    existing, _ = get_optional(release_key)
    if existing:
        for name in ("release_sha", "previous_success", "images", "artifact", "database"):
            if existing.get(name) != candidate[name]:
                raise ValueError("Existing candidate belongs to a different build plan")
        candidate = validate_manifest(existing)
    else:
        immutable_upload(release_key, canonical(candidate), "application/json")
    write_json(directory / "candidate.json", candidate)
    print("CMM_CANDIDATE_READY")


if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    parser.add_argument("operation", choices=("plan", "build"))
    parser.add_argument("--directory", required=True)
    args = parser.parse_args()
    directory = Path(args.directory)
    directory.mkdir(parents=True, exist_ok=True)
    target = assert_context()
    if args.operation == "plan":
        plan = plan_release(directory, target)
        with open(os.environ["GITHUB_OUTPUT"], "a", encoding="utf-8") as output:
            output.write(f"deployment_required={str(plan['deployment_required']).lower()}\n")
    else:
        build_release(directory, target)
