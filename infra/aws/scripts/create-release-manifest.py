"""Construct a candidate. Only the deployment controller can mark it successful."""
import argparse
import json
from pathlib import Path
from release_lib import REGISTRY, SERVICES, now, sha, validate_manifest, write_json


def create_candidate(plan, previous, previous_meta, images, artifact, database, run_id):
    validate_manifest(previous, successful=True)
    sha(plan["target_sha"])
    if plan["previous_release_sha"] != previous["release_sha"]:
        raise ValueError("Build plan base differs from current release")
    for service in SERVICES:
        if images[service]["tag"] != plan["services"][service]["target_tag"]:
            raise ValueError("Image does not match build plan")
    previous_ref = {"release_sha": previous["release_sha"],
                    "etag": previous_meta["ETag"], "version_id": previous_meta["VersionId"]}
    candidate = {
        "schema_version": 1, "environment": "prod", "status": "CANDIDATE",
        "deployment_type": "github-actions", "release_sha": plan["target_sha"],
        "ecr_registry": REGISTRY, "images": images, "artifact": artifact,
        "previous_success": previous_ref, "database": database,
        "github": {"run_id": str(run_id)}, "created_at_utc": now(),
        "succeeded_at_utc": None,
    }
    return validate_manifest(candidate)


if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    for name in ("plan", "previous", "previous-meta", "images", "artifact", "database", "run-id", "output"):
        parser.add_argument("--" + name, required=True)
    args = vars(parser.parse_args())
    read = lambda key: json.loads(Path(args[key]).read_text(encoding="utf-8"))
    result = create_candidate(read("plan"), read("previous"), read("previous_meta"),
                              read("images"), read("artifact"), read("database"), args["run_id"])
    write_json(args["output"], result)
