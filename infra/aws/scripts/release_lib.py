"""AWS CLI adapter. Exceptions never include command input or raw command output."""
import datetime
import json
import os
import subprocess
import sys
import tempfile
import re
import zlib
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parents[1] / "deploy"))
from release_protocol import (  # noqa: E402
    ACCOUNT, BUCKET, FILES, PREFIX, REGION, REGISTRY, SERVICES,
    archive_files, canonical, checksum, sha, validate_manifest,
    validate_http_response,
)


class AwsError(RuntimeError):
    def __init__(self, service, operation, stderr):
        self.code = next((code for code in (
            "PreconditionFailed", "ConditionalRequestConflict", "NoSuchKey", "404",
            "ImageNotFoundException", "InvocationDoesNotExist", "AccessDenied",
        ) if code in stderr), "AWSFailure")
        super().__init__(f"{service}:{operation} failed ({self.code})")


def now():
    return datetime.datetime.now(datetime.timezone.utc).isoformat()


def run(args, timeout=180, **kwargs):
    result = subprocess.run(args, capture_output=True, timeout=timeout, **kwargs)
    if result.returncode:
        raise RuntimeError(f"Command failed: {Path(args[0]).name} (exit {result.returncode})")
    return result.stdout


def aws(service, operation, *args):
    env = dict(os.environ, AWS_PAGER="", AWS_MAX_ATTEMPTS="3", AWS_RETRY_MODE="standard")
    result = subprocess.run(
        ["aws", service, operation, *map(str, args), "--region", REGION,
         "--output", "json", "--no-cli-pager", "--cli-connect-timeout", "10",
         "--cli-read-timeout", "60"], capture_output=True, text=True,
        encoding="utf-8", timeout=180, env=env,
    )
    if result.returncode:
        raise AwsError(service, operation, result.stderr)
    return json.loads(result.stdout) if result.stdout.strip() else {}


def git(*args):
    return run(["git", *args])


def get_object(key, version=None):
    with tempfile.TemporaryDirectory() as directory:
        output = Path(directory) / "object"
        args = ["--bucket", BUCKET, "--key", key]
        if version:
            args += ["--version-id", version]
        meta = aws("s3api", "get-object", *args, str(output))
        return output.read_bytes(), meta


def get_optional(key):
    try:
        data, meta = get_object(key)
        return json.loads(data), meta
    except AwsError as error:
        if error.code not in ("NoSuchKey", "404"):
            raise
        return None, None


def put_object(key, data, etag=None, create=False, content_type="application/json"):
    if not create and etag is None:
        raise ValueError("Every write requires a precondition")
    with tempfile.TemporaryDirectory() as directory:
        body = Path(directory) / "body"
        body.write_bytes(data)
        args = ["--bucket", BUCKET, "--key", key, "--body", str(body),
                "--server-side-encryption", "AES256", "--content-type", content_type]
        args += ["--if-none-match", "*"] if create else ["--if-match", etag]
        return aws("s3api", "put-object", *args)


def immutable_upload(key, data, content_type):
    try:
        return put_object(key, data, create=True, content_type=content_type)
    except AwsError as error:
        if error.code != "PreconditionFailed":
            raise
        existing, meta = get_object(key)
        if existing != data:
            raise RuntimeError("Existing release object differs; overwrite refused") from None
        return meta


def image_digest(service, tag):
    sha(tag)
    if service not in SERVICES:
        raise ValueError("Unknown service")
    result = aws("ecr", "describe-images", "--repository-name", f"cmm-prod-{service}",
                 "--image-ids", f"imageTag={tag}")
    details = result["imageDetails"]
    if len(details) != 1:
        raise ValueError("Expected exactly one immutable image")
    return details[0]["imageDigest"]


def migration_snapshot(commit):
    sha(commit)
    roots = ("backend/src/main/resources/db/", "infra/database/mock/migration/")
    entries = {}
    checksums = {}
    for record in git("ls-tree", "-r", "-z", commit, "--", *roots).split(b"\0"):
        if not record:
            continue
        metadata, path = record.split(b"\t", 1)
        mode, kind, oid = metadata.split()
        if mode not in (b"100644", b"100755") or kind != b"blob":
            raise ValueError("Linked migration files are forbidden")
        name = path.decode()
        if name.rsplit("/", 1)[-1].lower() == "readme.md":
            continue
        data = git("cat-file", "blob", oid.decode())
        entries[name] = checksum(data)
        if re.search(r"/(migration|migration-local)/[VR][^/]+\.sql$", name):
            checksums[name] = flyway_checksum(data)
    return {"source_commit": commit, "files": entries,
            "fingerprint": checksum(canonical(entries)), "flyway_checksums": checksums}


def flyway_checksum(data):
    # Flyway ChecksumCalculator: UTF-8, initial BOM removed, line endings omitted,
    # CRC32 converted to a signed Java int. No SQL placeholders are rewritten here.
    text = data.decode("utf-8-sig")
    value = zlib.crc32("".join(re.split(r"\r\n|\r|\n", text)).encode("utf-8"))
    return value if value < 2**31 else value - 2**32


def validate_db_history(history, snapshot):
    for service in ("backend", "mock-finance"):
        prefix = ("backend/src/main/resources/db/" if service == "backend"
                  else "infra/database/mock/")
        known = {Path(path).name: value for path, value in snapshot["flyway_checksums"].items()
                 if path.startswith(prefix)}
        required = {Path(path).name for path in snapshot["flyway_checksums"]
                    if path.startswith(prefix) and "/migration/" in path}
        lines = history[service]
        if "DB_CONNECTED" not in lines:
            raise ValueError("DB connection was not verified")
        if service == "mock-finance" and "MOCK_HTTP_DB_CONNECTED" not in lines:
            raise ValueError("Mock HTTP/DB connection was not verified")
        applied = set()
        for line in lines:
            if not line.startswith("HISTORY\t"):
                continue
            fields = line.split("\t")
            if len(fields) != 6 or fields[5] != "true":
                raise ValueError("Invalid/failed Flyway history row")
            script, checksum_value = fields[3:5]
            if script not in known or checksum_value != str(known[script]):
                raise ValueError("Flyway history differs from committed migration; manual review required")
            if script in applied:
                raise ValueError("Duplicate Flyway history entry")
            applied.add(script)
        if not required.issubset(applied):
            raise ValueError("Unapplied migrations exist; no app deployment is permitted")


def write_json(path, value):
    Path(path).parent.mkdir(parents=True, exist_ok=True)
    Path(path).write_bytes(canonical(value))
