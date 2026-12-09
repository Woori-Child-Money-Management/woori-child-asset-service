"""Version 1 release contract shared by CI, SSM and EC2 bootstrap (stdlib only)."""
import hashlib
import io
import json
import re
import tarfile
from pathlib import Path, PurePosixPath

SERVICES = ("backend", "frontend", "mock-finance")
ACCOUNT = "671181606474"
REGION = "ap-northeast-2"
BUCKET = f"cmm-prod-artifacts-{ACCOUNT}-{REGION}"
REGISTRY = f"{ACCOUNT}.dkr.ecr.{REGION}.amazonaws.com"
PREFIX = "infra/aws/deploy/"
FILES = ("compose.aws.yml", "deploy-app.sh", "prepare-secrets.sh",
         "prepare-rds-tls.sh", "cmm-app.service", "release_protocol.py",
         "release-runtime.py", "DbHistory.java")
LEGACY_FILES = FILES[:5]


def require(value, pattern, label):
    if not isinstance(value, str) or not re.fullmatch(pattern, value):
        raise ValueError(f"Invalid {label}")
    return value


def sha(value):
    return require(value, r"[a-f0-9]{40}", "commit SHA")


def canonical(value):
    return (json.dumps(value, sort_keys=True, indent=2) + "\n").encode()


def checksum(data):
    return hashlib.sha256(data).hexdigest()


def validate_http_response(path, expected, code, data):
    if code != expected:
        raise RuntimeError(f"HTTP smoke check failed: {path}")
    if path == "/api/health" and json.loads(data).get("status") != "UP":
        raise RuntimeError("Backend did not report UP")
    if path == "/api/v1/auth/csrf":
        csrf = json.loads(data).get("data", {})
        if not all(isinstance(csrf.get(key), str) and csrf[key] for key in ("headerName", "token")):
            raise RuntimeError("CSRF endpoint returned an invalid response")


def validate_manifest(value, successful=False):
    if value.get("schema_version") != 1 or value.get("environment") != "prod":
        raise ValueError("Unsupported release schema/environment")
    if value.get("status") not in ("CANDIDATE", "SUCCEEDED"):
        raise ValueError("Invalid release status")
    if successful and value["status"] != "SUCCEEDED":
        raise ValueError("Expected a successful release")
    sha(value["release_sha"])
    if value["ecr_registry"] != REGISTRY or set(value["images"]) != set(SERVICES):
        raise ValueError("Unexpected registry/services")
    for service in SERVICES:
        sha(value["images"][service]["tag"])
        require(value["images"][service]["digest"], r"sha256:[a-f0-9]{64}", "digest")
    artifact = value["artifact"]
    # Artifact commit and release/image commits are independent.
    require(artifact["key"], r"releases/[a-f0-9]{40}/deployment\.tar\.gz", "artifact key")
    if artifact["bucket"] != BUCKET:
        raise ValueError("Unexpected artifact bucket")
    require(artifact["version_id"], r"[A-Za-z0-9._-]{1,1024}", "object version")
    if artifact["version_id"] == "null":
        raise ValueError("An immutable S3 object version is required")
    require(artifact["sha256"], r"[a-f0-9]{64}", "artifact SHA256")
    return value


def release_env(manifest):
    validate_manifest(manifest)
    values = {"ECR_REGISTRY": REGISTRY, "RELEASE_SHA": manifest["release_sha"]}
    if len({manifest["images"][service]["tag"] for service in SERVICES}) == 1:
        values["IMAGE_TAG"] = manifest["images"]["backend"]["tag"]
    for service in SERVICES:
        key = service.upper().replace("-", "_")
        values[key + "_IMAGE_TAG"] = manifest["images"][service]["tag"]
        values[key + "_IMAGE_DIGEST"] = manifest["images"][service]["digest"]
    return "".join(f"{key}={value}\n" for key, value in values.items()).encode()


def archive_files(data, legacy=False):
    """Read all members before writing anything. Never use tar extractall."""
    if len(data) > 2 * 1024 * 1024:
        raise ValueError("Deployment archive is too large")
    allowed = {PREFIX + name for name in FILES}
    required = {PREFIX + name for name in (LEGACY_FILES if legacy else FILES)}
    result = {}
    total = 0
    with tarfile.open(fileobj=io.BytesIO(data), mode="r:gz") as archive:
        for entry in archive:
            path = PurePosixPath(entry.name)
            if path.is_absolute() or ".." in path.parts or "\\" in entry.name:
                raise ValueError("Unsafe archive path")
            if entry.isdir() and str(path) in ("infra", "infra/aws", "infra/aws/deploy"):
                continue
            if not entry.isfile() or entry.name not in allowed or entry.name in result:
                raise ValueError("Unexpected, duplicate or linked archive member")
            total += entry.size
            if entry.size > 512 * 1024 or total > 2 * 1024 * 1024:
                raise ValueError("Expanded deployment archive is too large")
            content = archive.extractfile(entry).read()
            if not content or b"\r" in content or b"\0" in content:
                raise ValueError("Empty/binary/CRLF deployment file")
            content.decode("utf-8")
            result[entry.name] = content
    if not required.issubset(result):
        raise ValueError("Incomplete deployment archive")
    return result
