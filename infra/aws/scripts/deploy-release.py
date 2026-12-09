"""Serial rolling deployment with a durable, conditional S3 recovery journal."""
import argparse
import copy
import datetime
import json
import os
import signal
import time
import urllib.error
import urllib.request
from pathlib import Path
from release_lib import (
    ACCOUNT, BUCKET, SERVICES, AwsError, aws, canonical, checksum, get_object,
    get_optional, image_digest, now, put_object, sha, validate_manifest, write_json,
    validate_db_history,
    git,
    validate_http_response,
)

ASG = "cmm-prod-app-asg"
DOCUMENT = "cmm-prod-app-release"
PROCESSES = ("HealthCheck", "ReplaceUnhealthy")
TERMINAL = {"Success", "Cancelled", "TimedOut", "Failed", "Undeliverable", "Terminated"}


def wait_until(probe, seconds=600):
    deadline = time.monotonic() + seconds
    while time.monotonic() < deadline:
        if probe():
            return
        time.sleep(5)
    raise TimeoutError("AWS state did not converge before deadline")


def inventory():
    groups = aws("autoscaling", "describe-auto-scaling-groups", "--auto-scaling-group-names", ASG)["AutoScalingGroups"]
    if len(groups) != 1:
        raise RuntimeError("Expected APP ASG")
    group = groups[0]
    if (group["MinSize"], group["DesiredCapacity"], group["MaxSize"]) != (2, 2, 2):
        raise RuntimeError("ASG capacity differs from reviewed 2/2/2 deployment design")
    if len(group["TargetGroupARNs"]) != 1:
        raise RuntimeError("Unexpected target group configuration")
    return group


def instance_ids(group, healthy=True):
    nodes = group["Instances"]
    if len(nodes) != 2 or any(node["LifecycleState"] != "InService" for node in nodes):
        raise RuntimeError("Exactly two InService instances are required")
    if healthy and any(node["HealthStatus"] != "Healthy" for node in nodes):
        raise RuntimeError("ASG instance is unhealthy")
    return sorted(node["InstanceId"] for node in nodes)


def targets(tg):
    return {row["Target"]["Id"]: row["TargetHealth"]["State"] for row in
            aws("elbv2", "describe-target-health", "--target-group-arn", tg)["TargetHealthDescriptions"]}


def smoke():
    result = {}
    for path, expected in (("/", 200), ("/api/health", 200), ("/api/v1/me", 401), ("/api/v1/auth/csrf", 200)):
        try:
            with urllib.request.urlopen("https://test.mykidfirstwon.store" + path, timeout=20) as response:
                code, data = response.status, response.read(65536)
        except urllib.error.HTTPError as error:
            code, data = error.code, b""
        validate_http_response(path, expected, code, data)
        result[path] = code
    return result


def owner_completed(run_id):
    request = urllib.request.Request(
        f"https://api.github.com/repos/Woori-Child-Money-Management/woori-child-asset-service/actions/runs/{int(run_id)}",
        headers={"Authorization": "Bearer " + os.environ["GH_TOKEN"],
                 "Accept": "application/vnd.github+json", "X-GitHub-Api-Version": "2022-11-28"})
    with urllib.request.urlopen(request, timeout=20) as response:
        return json.load(response)["status"] == "completed"


def compare_containers(before, after, previous, candidate):
    comparison = {}
    for node, old_report in before.items():
        new_report = after[node]
        reasons = new_report.get("reconciliation", {})
        comparison[node] = {}
        for service in SERVICES:
            old, new = old_report["images"][service], new_report["images"][service]
            changed = old["container_id"] != new["container_id"]
            image_changed = previous["images"][service] != candidate["images"][service]
            permitted = (reasons.get("compose_changed") or reasons.get("tls_changed") and service != "frontend"
                         or service in reasons.get("secret_files_changed", []))
            comparison[node][service] = {"container_changed": changed, "image_changed": image_changed,
                                        "configuration_exception": bool(permitted)}
            if changed and not image_changed and not permitted:
                raise RuntimeError(f"Unchanged service was unexpectedly recreated: {service}")
    return comparison


class Controller:
    def __init__(self, directory, document_version):
        if not str(document_version).isdigit() or int(document_version) < 1:
            raise ValueError("Set AWS_RELEASE_DOCUMENT_VERSION to the reviewed Terraform output")
        self.directory = Path(directory)
        self.directory.mkdir(parents=True, exist_ok=True)
        self.document_version = str(document_version)
        self.journal = None
        self.etag = None
        self.owned = False

    def record(self, **changes):
        updated = copy.deepcopy(self.journal)
        updated.update(changes, updated_at_utc=now())
        if updated.get("finished_at_utc"):
            updated["duration_seconds"] = round((datetime.datetime.fromisoformat(updated["finished_at_utc"])
                                                 - datetime.datetime.fromisoformat(updated["started_at_utc"])).total_seconds(), 3)
        meta = put_object("state/pending.json", canonical(updated), etag=self.etag)
        self.journal, self.etag = updated, meta["ETag"]
        write_json(self.directory / "deployment-report.json", self.journal)

    def acquire(self, previous, previous_meta, candidate, candidate_ref, group):
        existing, meta = get_optional("state/pending.json")
        if existing and existing.get("active", True):
            raise RuntimeError("Unfinished pending deployment; run the approved recover operation first")
        nodes = instance_ids(group)
        if group["SuspendedProcesses"] or targets(group["TargetGroupARNs"][0]) != {node: "healthy" for node in nodes}:
            raise RuntimeError("Pre-existing ASG suspension/target drift; refuse to take ownership")
        value = {"schema_version": 1, "active": True, "status": "PREFLIGHT",
                 "owner_run_id": os.environ["GITHUB_RUN_ID"], "started_at_utc": now(),
                 "previous": previous, "previous_meta": previous_meta,
                 "candidate": candidate, "candidate_ref": candidate_ref,
                 "instances_before": nodes, "target_group": group["TargetGroupARNs"][0],
                 "document_version": self.document_version,
                 "process_control_owned": False, "touched": [], "commands": [], "reports": {}}
        result = put_object("state/pending.json", canonical(value),
                            etag=meta["ETag"] if meta else None, create=meta is None)
        self.journal, self.etag = value, result["ETag"]
        self.owned = True
        self.record()

    def same_fleet(self):
        group = inventory()
        if instance_ids(group) != self.journal["instances_before"]:
            raise RuntimeError("APP membership changed during deployment; success cannot be committed")
        return group

    def command_status(self, command_id, node):
        try:
            return aws("ssm", "get-command-invocation", "--command-id", command_id, "--instance-id", node)
        except AwsError as error:
            if error.code != "InvocationDoesNotExist":
                raise
            return {"Status": "Pending"}

    def ssm(self, node, mode, ref):
        # Intent is durable before SendCommand; network uncertainty never clears the lock.
        self.record(command_intent={"instance": node, "mode": mode, "at_utc": now()})
        response = aws("ssm", "send-command", "--document-name", DOCUMENT,
                       "--document-version", self.document_version, "--instance-ids", node,
                       "--timeout-seconds", "60", "--max-concurrency", "1", "--max-errors", "0",
                       "--parameters", json.dumps({"Mode": [mode], "ManifestKey": [ref["key"]],
                                                    "ManifestVersion": [ref["version_id"]]}))
        command_id = response["Command"]["CommandId"]
        commands = self.journal["commands"] + [{"id": command_id, "instance": node, "mode": mode}]
        self.record(commands=commands, command_intent=None)
        result = {}

        def finished():
            nonlocal result
            result = self.command_status(command_id, node)
            return result["Status"] in TERMINAL

        wait_until(finished, seconds=1650)
        if result["Status"] != "Success":
            raise RuntimeError(f"SSM {mode} failed: {result['Status']}")
        lines = [line.removeprefix("CMM_RESULT=") for line in result.get("StandardOutputContent", "").splitlines()
                 if line.startswith("CMM_RESULT=")]
        if len(lines) != 1:
            raise RuntimeError("SSM result missing or truncated")
        return json.loads(lines[0])

    def process_control(self):
        self.record(process_control_owned=True)  # intent before mutation
        aws("autoscaling", "suspend-processes", "--auto-scaling-group-name", ASG,
            "--scaling-processes", *PROCESSES)

    def restore_processes(self):
        if self.journal["process_control_owned"]:
            aws("autoscaling", "resume-processes", "--auto-scaling-group-name", ASG,
                "--scaling-processes", *PROCESSES)
            self.record(process_control_owned=False)

    def roll_node(self, node, ref, phase):
        tg = self.journal["target_group"]
        health = targets(tg)
        other = set(health) - {node}
        if not any(health[key] == "healthy" for key in other):
            raise RuntimeError("No healthy peer remains; refuse traffic drain")
        touched = list(dict.fromkeys(self.journal["touched"] + [node]))
        self.record(status=phase, touched=touched, drained_instance=node)
        aws("elbv2", "deregister-targets", "--target-group-arn", tg, "--targets", f"Id={node},Port=80")
        wait_until(lambda: targets(tg).get(node, "unused") == "unused", seconds=180)
        report = self.ssm(node, "apply", ref)
        self.record(reports={**self.journal["reports"], node: report})
        aws("elbv2", "register-targets", "--target-group-arn", tg, "--targets", f"Id={node},Port=80")
        wait_until(lambda: targets(tg).get(node) == "healthy", seconds=300)
        self.record(drained_instance=None)

    def verify_images(self, manifest):
        for service in SERVICES:
            image = manifest["images"][service]
            if image_digest(service, image["tag"]) != image["digest"]:
                raise RuntimeError("ECR digest differs from manifest")
        data, _ = get_object(manifest["artifact"]["key"], manifest["artifact"]["version_id"])
        if checksum(data) != manifest["artifact"]["sha256"]:
            raise RuntimeError("Release artifact checksum mismatch")

    def check_current(self):
        data, meta = get_object("state/current.json")
        if meta["ETag"] != self.journal["previous_meta"]["ETag"] or json.loads(data) != self.journal["previous"]:
            raise RuntimeError("Current changed; refuse stale deployment/rollback")

    def deploy(self, candidate):
        validate_manifest(candidate)
        if candidate["status"] != "CANDIDATE" or candidate["release_sha"] != os.environ["GITHUB_SHA"]:
            raise ValueError("Candidate must match workflow SHA")
        if candidate["database"]["migration_required"] or not candidate["database"]["automatic_rollback_compatible"]:
            raise ValueError("Unreviewed/incompatible DB changes cannot deploy")
        data, meta = get_object("state/current.json")
        previous = validate_manifest(json.loads(data), successful=True)
        if any(candidate["previous_success"][key] != expected for key, expected in (
            ("etag", meta["ETag"]), ("version_id", meta["VersionId"]), ("release_sha", previous["release_sha"]))):
            raise RuntimeError("Candidate is stale; current success has changed")
        candidate_key = f"releases/{candidate['release_sha']}/release.json"
        stored, stored_meta = get_object(candidate_key)
        if json.loads(stored) != candidate:
            raise RuntimeError("Candidate artifact differs from S3 release")
        self.verify_images(candidate)
        self.verify_images(previous)
        group = inventory()
        self.acquire(previous, {key: meta[key] for key in ("ETag", "VersionId")}, candidate,
                     {"key": candidate_key, "version_id": stored_meta["VersionId"]}, group)
        try:
            previous_ref = {"key": "state/current.json", "version_id": meta["VersionId"]}
            before = {node: self.ssm(node, "inspect", previous_ref) for node in self.journal["instances_before"]}
            history = self.ssm(self.journal["instances_before"][0], "inspect-db", previous_ref)
            self.record(before=before, db_history=history)
            validate_db_history(history, candidate["database"]["snapshot"])
            self.same_fleet()
            self.check_current()
            self.process_control()
            for node in self.journal["instances_before"]:
                self.same_fleet()
                self.roll_node(node, self.journal["candidate_ref"], "DEPLOYING")
            after = {node: self.ssm(node, "inspect", self.journal["candidate_ref"])
                     for node in self.journal["instances_before"]}
            for node in after:
                after[node]["reconciliation"] = self.journal["reports"][node].get("reconciliation", {})
            self.record(after=after, smoke=smoke())
            comparison = compare_containers(before, after, previous, candidate)
            self.record(container_comparison=comparison)
            self.same_fleet()
            self.check_current()
            if targets(self.journal["target_group"]) != {node: "healthy" for node in self.journal["instances_before"]}:
                raise RuntimeError("Final target registration/health differs")
            self.restore_processes()
            if self.same_fleet()["SuspendedProcesses"]:
                raise RuntimeError("ASG still has suspended processes after cleanup")
            # Exact compare-and-swap is the commit point. Everything before it is reversible.
            succeeded = copy.deepcopy(candidate)
            succeeded.update(status="SUCCEEDED", succeeded_at_utc=now())
            succeeded["infrastructure"] = {"asg_name": ASG, "launch_template": self.same_fleet().get("LaunchTemplate")}
            succeeded["github"]["deployment_run_id"] = os.environ["GITHUB_RUN_ID"]
            self.record(status="COMMITTING")
            result = put_object("state/current.json", canonical(succeeded), etag=meta["ETag"])
            self.record(status="SUCCEEDED", active=False, current_version_id=result["VersionId"],
                        instances_after=instance_ids(inventory()), finished_at_utc=now())
        except BaseException as error:
            try:
                self.recover(in_process=True)
                if self.journal["status"] == "SUCCEEDED":
                    return  # Lost commit response has been conclusively reconciled.
            except BaseException:
                # Persist only error categories. Never print SSM raw output or credentials.
                self.record(status="RECOVERY_REQUIRED", error_type=type(error).__name__)
                try:
                    self.restore_processes()
                except Exception:
                    pass
            raise

    def recover(self, in_process=False):
        if self.journal is None:
            value, meta = get_optional("state/pending.json")
            if not value or not value.get("active"):
                raise ValueError("No active pending release to recover")
            if not owner_completed(value["owner_run_id"]):
                raise RuntimeError("Owning Actions run is still active; recovery cannot steal its lock")
            self.journal, self.etag = value, meta["ETag"]
            validate_manifest(value["previous"], successful=True)
            validate_manifest(value["candidate"])
            # Recovery uses the exact reviewed document version used by the failed run.
            self.document_version = value["document_version"]
            self.record(recovery_run_id=os.environ["GITHUB_RUN_ID"])
            self.owned = True
        current_data, _ = get_object("state/current.json")
        current = json.loads(current_data)
        candidate = self.journal["candidate"]
        committed = (current.get("status") == "SUCCEEDED" and current["release_sha"] == candidate["release_sha"]
                     and current.get("github", {}).get("deployment_run_id") == self.journal["owner_run_id"])
        if self.journal.get("command_intent"):
            # SendCommand might have succeeded without returning its ID. Never guess.
            raise RuntimeError("Uncertain SSM submission; operator must establish quiescence before recovery")
        for item in self.journal["commands"]:
            if self.command_status(item["id"], item["instance"])["Status"] not in TERMINAL:
                aws("ssm", "cancel-command", "--command-id", item["id"], "--instance-ids", item["instance"])
                wait_until(lambda: self.command_status(item["id"], item["instance"])["Status"] in TERMINAL, seconds=180)
        if committed:
            ref = {"key": "state/current.json", "version_id": get_object("state/current.json")[1]["VersionId"]}
            for node in instance_ids(inventory()):
                self.ssm(node, "inspect", ref)
            smoke()
            self.restore_processes()
            group = inventory()
            if group["SuspendedProcesses"] or targets(self.journal["target_group"]) != {
                node: "healthy" for node in instance_ids(group)
            }:
                raise RuntimeError("Committed release cleanup is incomplete")
            self.record(status="SUCCEEDED", active=False, finished_at_utc=now())
            return
        self.check_current()
        if not candidate["database"]["automatic_rollback_compatible"]:
            raise RuntimeError("DB compatibility forbids automatic image rollback")
        self.verify_images(self.journal["previous"])
        if self.journal["touched"]:
            self.process_control()
            ref = {"key": "state/current.json", "version_id": self.journal["previous_meta"]["VersionId"]}
            # Dynamic ASG discovery includes any replacement node already running baseline.
            health = targets(self.journal["target_group"])
            # Restore the drained/failed node while its healthy peer serves traffic,
            # then roll back that peer. This also handles second-node failures.
            nodes = sorted(instance_ids(inventory(), healthy=False), key=lambda node: health.get(node) == "healthy")
            for node in nodes:
                self.roll_node(node, ref, "ROLLING_BACK")
        smoke()
        self.restore_processes()
        group = inventory()
        nodes = instance_ids(group)
        if group["SuspendedProcesses"] or targets(self.journal["target_group"]) != {node: "healthy" for node in nodes}:
            raise RuntimeError("Rollback cleanup is incomplete")
        self.record(status="ROLLED_BACK", active=False, instances_after=nodes, finished_at_utc=now())


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("operation", choices=("deploy", "recover"))
    parser.add_argument("--directory", required=True)
    parser.add_argument("--document-version", required=True)
    args = parser.parse_args()
    if os.environ.get("GITHUB_REF") != "refs/heads/main" or os.environ.get("GITHUB_EVENT_NAME") != "workflow_dispatch":
        raise ValueError("Deployment requires workflow_dispatch on main")
    if aws("sts", "get-caller-identity")["Account"] != ACCOUNT:
        raise ValueError("Wrong account")
    if git("rev-parse", "HEAD").decode().strip() != os.environ.get("GITHUB_SHA"):
        raise ValueError("Checkout differs from workflow SHA")
    controller = Controller(args.directory, args.document_version)
    signal.signal(signal.SIGTERM, lambda *_: (_ for _ in ()).throw(InterruptedError("Workflow interrupted")))
    if args.operation == "recover":
        try:
            controller.recover()
        except BaseException as error:
            if controller.owned:
                try:
                    controller.record(status="RECOVERY_REQUIRED", error_type=type(error).__name__)
                finally:
                    controller.restore_processes()
            raise
    else:
        candidate = json.loads((Path(args.directory) / "candidate.json").read_text())
        controller.deploy(candidate)


if __name__ == "__main__":
    main()
