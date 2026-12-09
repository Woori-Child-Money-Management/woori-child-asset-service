"""Reset the production service DB to the presentation baseline (operator tool, local AWS CLI).

  python infra/aws/scripts/demo-reset.py               # dry run: report only, service keeps running
  python infra/aws/scripts/demo-reset.py --apply RESET # stop backend on both nodes, reset, start again

The reset itself is infra/aws/demo/DemoReset.java, run on the first APP node in a throwaway container
with the backend's own JDBC driver, TLS files and secrets env file (same as the CD DB history probe).
Take an RDS manual snapshot before --apply; see docs/infra/aws-demo-reset.md.
Output carries table names, counts and synthetic demo IDs only.
"""
import argparse
import base64
import gzip
import hashlib
import json
import sys
import tempfile
import time
from pathlib import Path

from release_lib import ACCOUNT, AwsError, aws, get_optional

ASG = "cmm-prod-app-asg"
PROCESSES = ("HealthCheck", "ReplaceUnhealthy")
DEMO = Path(__file__).resolve().parents[1] / "demo"
TERMINAL = {"Success", "Cancelled", "TimedOut", "Failed", "Undeliverable", "Terminated"}
COMPOSE = ("docker compose --env-file /opt/cmm/release.env -p cmm-prod "
           "-f /opt/cmm/deploy/compose.aws.yml")
NODE_PRELUDE = """set -euo pipefail
exec 9>/run/lock/cmm-release.lock
flock -n 9 || { echo "NODE_RELEASE_LOCK_BUSY"; exit 3; }
"""


def log(message):
    print(f"[demo-reset] {message}", flush=True)


def ssm(node, script, comment, timeout=600):
    with tempfile.TemporaryDirectory() as directory:
        # A file keeps the payload clear of the Windows command-line length limit.
        parameters = Path(directory) / "parameters.json"
        parameters.write_text(json.dumps({"commands": [script], "executionTimeout": [str(timeout)]}),
                              encoding="utf-8")
        command_id = aws("ssm", "send-command", "--instance-ids", node, "--document-name", "AWS-RunShellScript",
                         "--comment", comment, "--timeout-seconds", timeout,
                         "--parameters", "file://" + str(parameters))["Command"]["CommandId"]
    deadline = time.monotonic() + timeout + 120
    while time.monotonic() < deadline:
        time.sleep(4)
        try:
            result = aws("ssm", "get-command-invocation", "--command-id", command_id, "--instance-id", node)
        except AwsError as error:
            if error.code == "InvocationDoesNotExist":
                continue
            raise
        if result["Status"] in TERMINAL:
            return result["Status"], result["StandardOutputContent"]
    raise TimeoutError(f"SSM command on {node} did not finish")


def preflight():
    if aws("sts", "get-caller-identity")["Account"] != ACCOUNT:
        raise RuntimeError("AWS credentials are not for the production account")
    pending, _ = get_optional("state/pending.json")
    if pending and pending.get("active", True):
        raise RuntimeError("A deployment journal is active; finish or recover it first")
    group = aws("autoscaling", "describe-auto-scaling-groups",
                "--auto-scaling-group-names", ASG)["AutoScalingGroups"][0]
    nodes = group["Instances"]
    if len(nodes) != 2 or any(n["LifecycleState"] != "InService" or n["HealthStatus"] != "Healthy" for n in nodes):
        raise RuntimeError("Exactly two InService, Healthy APP instances are required")
    if group["SuspendedProcesses"]:
        raise RuntimeError("ASG already has suspended processes; refuse to take process control")
    tg = group["TargetGroupARNs"][0]
    health = {row["Target"]["Id"]: row["TargetHealth"]["State"] for row in
              aws("elbv2", "describe-target-health", "--target-group-arn", tg)["TargetHealthDescriptions"]}
    ids = sorted(n["InstanceId"] for n in nodes)
    if health != {node: "healthy" for node in ids}:
        raise RuntimeError("Target group is not healthy on both APP instances")
    return ids, tg


def reset_script(mode):
    files = {name: (DEMO / name).read_bytes() for name in ("DemoReset.java", "demo-baseline.tsv")}
    writes = "".join(
        f'echo {base64.b64encode(gzip.compress(data, mtime=0)).decode()} | base64 -d | gunzip > "$W/{name}"\n'
        f'echo "{hashlib.sha256(data).hexdigest()}  $W/{name}" | sha256sum -c --quiet -\n'
        for name, data in files.items())
    return NODE_PRELUDE + f"""W=$(mktemp -d); trap 'rm -rf "$W"' EXIT
B=$({COMPOSE} ps -a -q backend | head -1)
[ -n "$B" ] || {{ echo "NO_BACKEND_CONTAINER"; exit 4; }}
docker cp "$B:/app/app.jar" "$W/app.jar"
python3 - "$W" <<'PY'
import re, sys, zipfile
w = sys.argv[1]
jar = zipfile.ZipFile(w + "/app.jar")
drivers = [n for n in jar.namelist() if re.fullmatch(r"BOOT-INF/lib/mysql-connector-j-[A-Za-z0-9.-]+[.]jar", n)]
if len(drivers) != 1:
    sys.exit("Expected one JDBC driver")
open(w + "/driver.jar", "wb").write(jar.read(drivers[0]))
PY
rm -f "$W/app.jar"
{writes}chmod -R a+rX "$W"
set +e
docker run --rm --read-only --cap-drop ALL --security-opt no-new-privileges --memory 384m \\
  --tmpfs /tmp:rw,noexec,nosuid,size=64m --network cmm-prod_web-network \\
  --env-file /opt/cmm/secrets/backend.env \\
  --mount type=bind,source="$W",target=/probe,readonly \\
  --mount type=bind,source=/opt/cmm/tls,target=/run/cmm/tls,readonly \\
  --entrypoint java eclipse-temurin:21-jdk -XX:MaxRAMPercentage=65 \\
  --class-path /probe/driver.jar /probe/DemoReset.java {mode} /probe/demo-baseline.tsv 2>&1 \\
  | grep -v '^Picked up'
code=${{PIPESTATUS[0]}}
echo "DEMO_RESET_EXIT $code"
exit $code
"""


STOP = NODE_PRELUDE + f"{COMPOSE} stop backend\necho BACKEND_STOPPED\n"
START = NODE_PRELUDE + f"""{COMPOSE} start backend
for i in $(seq 1 60); do
  if curl -fsS -o /dev/null --max-time 5 http://127.0.0.1/api/health; then echo BACKEND_HEALTHY; exit 0; fi
  sleep 5
done
echo BACKEND_NOT_HEALTHY; exit 5
"""


def run_reset(node, mode):
    status, output = ssm(node, reset_script(mode), f"demo reset {mode}")
    print(output.rstrip())
    marker = "DEMO_RESET_APPLIED" if mode == "--apply" else "DEMO_RESET_DRY_RUN"
    return status == "Success" and marker in output


def apply(nodes, tg):
    log("suspending ASG HealthCheck/ReplaceUnhealthy")
    aws("autoscaling", "suspend-processes", "--auto-scaling-group-name", ASG, "--scaling-processes", *PROCESSES)
    stopped, ok = [], False
    try:
        for node in nodes:
            status, output = ssm(node, STOP, "demo reset: stop backend", timeout=180)
            if status != "Success" or "BACKEND_STOPPED" not in output:
                raise RuntimeError(f"backend stop failed on {node}")
            stopped.append(node)
            log(f"backend stopped on {node}")
        ok = run_reset(nodes[0], "--apply")
    finally:
        failed = []
        for node in stopped:
            status, output = ssm(node, START, "demo reset: start backend", timeout=420)
            log(f"backend start on {node}: {'healthy' if 'BACKEND_HEALTHY' in output else 'NOT HEALTHY'}")
            if status != "Success":
                failed.append(node)
        deadline = time.monotonic() + 300
        while not failed and time.monotonic() < deadline:
            health = {row["Target"]["Id"]: row["TargetHealth"]["State"] for row in aws(
                "elbv2", "describe-target-health", "--target-group-arn", tg)["TargetHealthDescriptions"]}
            if health == {node: "healthy" for node in nodes}:
                break
            time.sleep(10)
        else:
            if not failed:
                failed.append("target-group")
        if failed:
            log(f"LEAVING ASG processes suspended: unhealthy {failed}; inspect, then resume manually")
        else:
            aws("autoscaling", "resume-processes", "--auto-scaling-group-name", ASG,
                "--scaling-processes", *PROCESSES)
            log("ASG processes resumed; both targets healthy")
    return ok and not failed


def main():
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("--apply", metavar="CONFIRM", help="type RESET to stop the backend and reset the DB")
    args = parser.parse_args()
    if args.apply is not None and args.apply != "RESET":
        parser.error("--apply requires the confirmation word RESET")
    nodes, tg = preflight()
    log(f"nodes {nodes}; DB command runs on {nodes[0]}")
    if args.apply is None:
        ok = run_reset(nodes[0], "--dry-run")
        log("dry run finished" if ok else "dry run FAILED or refused")
    else:
        ok = apply(nodes, tg)
        log("reset finished: everyone is logged out; start the presentation from login" if ok
            else "reset FAILED (the DB transaction rolls back on any refusal)")
    sys.exit(0 if ok else 1)


if __name__ == "__main__":
    main()
