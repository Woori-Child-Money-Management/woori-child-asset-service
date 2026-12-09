#!/usr/bin/env python3
"""Trusted SSM/boot runner. Never evaluate manifest values as shell commands."""
import argparse
import fcntl
import json
import os
import re
import shutil
import subprocess
import tempfile
import urllib.error
import urllib.request
import zipfile
from pathlib import Path
from release_protocol import (
    BUCKET, PREFIX, REGISTRY, SERVICES, archive_files, canonical, checksum,
    release_env, require, validate_manifest,
    validate_http_response,
)

ROOT = Path("/opt/cmm")
LOCK_FD = None


def command(args, timeout=1200):
    result = subprocess.run(args, capture_output=True, timeout=timeout,
                            pass_fds=() if LOCK_FD is None else (LOCK_FD,))
    if result.returncode:
        raise RuntimeError(f"Node command failed: {Path(args[0]).name} (exit {result.returncode})")
    return result.stdout


def download(key, version=None):
    with tempfile.TemporaryDirectory() as directory:
        output = Path(directory) / "object"
        args = ["aws", "s3api", "get-object", "--region", "ap-northeast-2", "--bucket", BUCKET, "--key", key]
        if version:
            require(version, r"[A-Za-z0-9._-]{1,1024}", "version")
            args += ["--version-id", version]
        args += [str(output), "--no-cli-pager", "--output", "json"]
        meta = json.loads(command(args, timeout=180))
        return output.read_bytes(), meta


def atomic_write(path, data, mode):
    path.parent.mkdir(parents=True, exist_ok=True)
    fd, temporary = tempfile.mkstemp(dir=path.parent)
    try:
        with os.fdopen(fd, "wb") as output:
            output.write(data)
            output.flush()
            os.fsync(output.fileno())
        os.chmod(temporary, mode)
        os.replace(temporary, path)
    finally:
        if os.path.exists(temporary):
            os.unlink(temporary)


def compose(*args):
    return command(["docker", "compose", "--env-file", str(ROOT / "release.env"),
                    "-p", "cmm-prod", "-f", str(ROOT / "deploy/compose.aws.yml"), *args])


def http_check(base="http://127.0.0.1"):
    result = {}
    for path, expected in (("/", 200), ("/api/health", 200),
                           ("/api/v1/me", 401), ("/api/v1/auth/csrf", 200)):
        try:
            with urllib.request.urlopen(base + path, timeout=10) as response:
                code, data = response.status, response.read(65536)
        except urllib.error.HTTPError as error:
            code, data = error.code, b""
        validate_http_response(path, expected, code, data)
        result[path] = code
    return result


def inspect(manifest):
    images = {}
    for service in SERVICES:
        cid = compose("ps", "-q", service).decode().strip()
        require(cid, r"[a-f0-9]{12,64}", "container ID")
        # Parse raw inspect locally. Only the allowlisted result leaves this process.
        container = json.loads(command(["docker", "inspect", cid]))[0]
        if container["State"]["Status"] != "running":
            raise RuntimeError("Container is not running")
        tag = manifest["images"][service]["tag"]
        ref = f"{REGISTRY}/cmm-prod-{service}:{tag}"
        local_image = json.loads(command(["docker", "image", "inspect", ref]))[0]
        expected_digest = f"{REGISTRY}/cmm-prod-{service}@{manifest['images'][service]['digest']}"
        if (container["Image"] != local_image["Id"] or container["Config"]["Image"] != ref
                or expected_digest not in local_image.get("RepoDigests", [])):
            raise RuntimeError(f"Running image/digest mismatch: {service}")
        if service == "backend":
            env = dict(value.split("=", 1) for value in container["Config"]["Env"])
            for key in ("SPRING_FLYWAY_ENABLED", "DEMO_DATA_INITIALIZE",
                        "DEMO_LEGACY_FIXTURES_ENABLED", "DEMO_PASSWORD_INITIALIZE"):
                if env.get(key) != "false":
                    raise RuntimeError("Unsafe runtime DB initialization setting")
        images[service] = {"container_id": cid, "image_id": container["Image"],
                           "tag": tag, "digest": manifest["images"][service]["digest"]}
    return {"images": images, "http": http_check(), "initialization_disabled": True}


def db_history():
    """Use the app's exact JDBC driver, TLS and credentials; SELECT history only."""
    with tempfile.TemporaryDirectory() as directory:
        work = Path(directory)
        backend = compose("ps", "-q", "backend").decode().strip()
        require(backend, r"[a-f0-9]{12,64}", "container ID")
        command(["docker", "cp", f"{backend}:/app/app.jar", str(work / "app.jar")])
        with zipfile.ZipFile(work / "app.jar") as jar:
            drivers = [name for name in jar.namelist()
                       if re.fullmatch(r"BOOT-INF/lib/mysql-connector-j-[A-Za-z0-9.-]+\.jar", name)]
            if len(drivers) != 1:
                raise ValueError("Expected one JDBC driver")
            (work / "driver.jar").write_bytes(jar.read(drivers[0]))
        shutil.copyfile(Path(__file__).with_name("DbHistory.java"), work / "DbHistory.java")
        result = {}
        for service, network in (("backend", "web-network"), ("mock-finance", "finance-network")):
            output = command(["docker", "run", "--rm", "--read-only", "--cap-drop", "ALL",
                              "--security-opt", "no-new-privileges", "--memory", "256m",
                              "--tmpfs", "/tmp:rw,noexec,nosuid,size=64m",
                              "--network", f"cmm-prod_{network}", "--env-file", str(ROOT / f"secrets/{service}.env"),
                              "--mount", f"type=bind,source={work},target=/probe,readonly",
                              "--mount", f"type=bind,source={ROOT / 'tls'},target=/run/cmm/tls,readonly",
                              "--entrypoint", "java", "eclipse-temurin:21-jdk",
                              "-XX:MaxRAMPercentage=65", "--class-path", "/probe/driver.jar", "/probe/DbHistory.java"])
            result[service] = output.decode().strip().splitlines()
        return result


def apply(manifest):
    artifact = manifest["artifact"]
    data, _ = download(artifact["key"], artifact["version_id"])
    if checksum(data) != artifact["sha256"]:
        raise ValueError("Artifact checksum mismatch")
    # Baseline archive contains the five original deploy files. Allow it only for
    # explicit rollback to a successful manifest, retaining this trusted runner.
    files = archive_files(data, legacy=manifest.get("deployment_type") == "manual-baseline"
                          and manifest["status"] == "SUCCEEDED")
    with tempfile.TemporaryDirectory() as directory:
        for path, content in files.items():
            if path.endswith(".sh"):
                script = Path(directory) / Path(path).name
                script.write_bytes(content)
                command(["bash", "-n", str(script)])
    config_files = {"compose": ROOT / "deploy/compose.aws.yml", "tls": ROOT / "tls/rds-truststore.p12",
                    "backend": ROOT / "secrets/backend.env", "mock-finance": ROOT / "secrets/mock-finance.env"}
    def fingerprints():
        return {name: checksum(path.read_bytes()) if path.exists() else None for name, path in config_files.items()}
    before = fingerprints()
    for path, content in files.items():
        name = path.removeprefix(PREFIX)
        destination = (Path("/etc/systemd/system/cmm-app.service") if name == "cmm-app.service"
                       else ROOT / "deploy" / name)
        atomic_write(destination, content, 0o750 if name.endswith(".sh") else 0o644)
    atomic_write(ROOT / "release.env", release_env(manifest), 0o600)
    command(["systemd-analyze", "verify", "/etc/systemd/system/cmm-app.service"])
    command(["systemctl", "daemon-reload"])
    command(["bash", str(ROOT / "deploy/deploy-app.sh"), "--check"])
    command(["bash", str(ROOT / "deploy/deploy-app.sh"), "--deploy"])
    command(["systemctl", "enable", "cmm-app.service"])
    result = inspect(manifest)
    after = fingerprints()
    result["reconciliation"] = {"compose_changed": before["compose"] != after["compose"],
                                "tls_changed": before["tls"] != after["tls"],
                                "secret_files_changed": [name for name in ("backend", "mock-finance")
                                                         if before[name] != after[name]]}
    atomic_write(ROOT / "installed-release.json", canonical(manifest), 0o600)
    return result


def main():
    global LOCK_FD
    parser = argparse.ArgumentParser()
    parser.add_argument("mode", choices=("inspect", "inspect-db", "apply", "bootstrap"))
    parser.add_argument("--key", default="state/current.json")
    parser.add_argument("--version")
    args = parser.parse_args()
    if os.geteuid() != 0:
        raise ValueError("Root required")
    require(args.key, r"state/current\.json|releases/[a-f0-9]{40}/release\.json", "manifest key")
    os.umask(0o077)
    os.environ["AWS_PAGER"] = ""
    with open("/run/lock/cmm-release.lock", "w") as lock:
        fcntl.flock(lock, fcntl.LOCK_EX | fcntl.LOCK_NB)
        # A killed SSM Python process must not release the lock while its child
        # deployment shell is still changing containers.
        LOCK_FD = lock.fileno()
        for attempt in range(3):
            data, meta = download(args.key, args.version)
            manifest = validate_manifest(json.loads(data), successful=args.key == "state/current.json")
            if args.mode == "inspect":
                result = inspect(manifest)
            elif args.mode == "inspect-db":
                result = db_history()
            else:
                result = apply(manifest)
            if args.mode != "bootstrap":
                break
            # A release may commit while a replacement EC2 is bootstrapping.
            _, latest = download("state/current.json")
            if meta["ETag"] == latest["ETag"]:
                break
        else:
            raise RuntimeError("Current changed repeatedly during bootstrap")
    print("CMM_RESULT=" + json.dumps(result, separators=(",", ":")))


if __name__ == "__main__":
    try:
        main()
    except Exception as error:
        # Do not dump container inspect/env, SSM stdout or DB exception details.
        print(f"CMM_NODE_FAILED: {type(error).__name__}", flush=True)
        raise SystemExit(1)
