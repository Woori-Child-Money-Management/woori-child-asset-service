#!/bin/bash
set -Eeuo pipefail

umask 077

exec > >(tee -a /var/log/cmm-bootstrap.log) 2>&1

trap 'echo "CMM_BOOTSTRAP_FAILED line=$LINENO" >&2' ERR

echo "CMM_BOOTSTRAP_START"

# 1. Release configuration from Terraform

export AWS_DEFAULT_REGION="${aws_region}"
export AWS_PAGER=""

ARTIFACT_BUCKET="${artifact_bucket}"
RELEASE_SHA="${release_sha}"
IMAGE_TAG="${image_tag}"
ARTIFACT_VERSION_ID="${artifact_version_id}"
ARTIFACT_SHA256="${artifact_sha256}"
ECR_REGISTRY="${ecr_registry}"

echo "RELEASE_SHA=$RELEASE_SHA"
echo "IMAGE_TAG=$IMAGE_TAG"

# 2. Install Docker

dnf install -y docker

systemctl enable --now docker

# 3. Install Docker Compose

COMPOSE_VERSION="v5.6.0"

install -d -m 0755 /usr/local/lib/docker/cli-plugins

curl --fail --silent --show-error \
  --location \
  --retry 3 \
  --connect-timeout 10 \
  --max-time 300 \
  "https://github.com/docker/compose/releases/download/$COMPOSE_VERSION/docker-compose-linux-x86_64" \
  -o /usr/local/lib/docker/cli-plugins/docker-compose

chmod 0755 /usr/local/lib/docker/cli-plugins/docker-compose

# 4. Enable SSM

systemctl enable --now amazon-ssm-agent

# 5. Create application directories

install -d -m 0755 /opt/cmm
install -d -m 0755 /opt/cmm/deploy
install -d -m 0700 /opt/cmm/secrets
install -d -m 0755 /opt/cmm/tls

# 6. Verify required tools

for cmd in aws docker curl python3 flock tar sha256sum; do
  command -v "$cmd" >/dev/null
done

docker --version
docker compose version

systemctl is-active docker
systemctl is-active amazon-ssm-agent

# 7. Download pinned deployment artifact

WORK_DIR=$(mktemp -d /tmp/cmm-bootstrap.XXXXXX)

trap 'rm -rf "$WORK_DIR"' EXIT

echo "CMM_ARTIFACT_DOWNLOAD_START"

aws s3api get-object \
  --bucket "$ARTIFACT_BUCKET" \
  --key "releases/$RELEASE_SHA/deployment.tar.gz" \
  --version-id "$ARTIFACT_VERSION_ID" \
  "$WORK_DIR/deployment.tar.gz"

echo "CMM_ARTIFACT_DOWNLOAD_SUCCESS"

# 8. Verify artifact checksum

printf '%s  %s\n' \
  "$ARTIFACT_SHA256" \
  "$WORK_DIR/deployment.tar.gz" \
  | sha256sum -c -

echo "CMM_ARTIFACT_CHECKSUM_SUCCESS"

# 9. Extract deployment artifact

install -d -m 0700 "$WORK_DIR/extracted"

tar -xzf "$WORK_DIR/deployment.tar.gz" \
  -C "$WORK_DIR/extracted" \
  --no-same-owner \
  --no-same-permissions

SOURCE_DIR="$WORK_DIR/extracted/infra/aws/deploy"

# 10. Verify deployment files and LF

for file in \
  compose.aws.yml \
  prepare-rds-tls.sh \
  prepare-secrets.sh \
  deploy-app.sh \
  cmm-app.service
do
  test -s "$SOURCE_DIR/$file"

  CR_COUNT=$(tr -cd '\r' < "$SOURCE_DIR/$file" | wc -c)

  if [[ "$CR_COUNT" -ne 0 ]]; then
    echo "CRLF detected: $file" >&2
    exit 1
  fi

  echo "LF_CHECK_SUCCESS: $file"
done

for script in \
  deploy-app.sh \
  prepare-rds-tls.sh \
  prepare-secrets.sh
do
  bash -n "$SOURCE_DIR/$script"
done

echo "CMM_ARTIFACT_VALIDATION_SUCCESS"

# 11. Install deployment files

install -m 0644 \
  "$SOURCE_DIR/compose.aws.yml" \
  /opt/cmm/deploy/compose.aws.yml

for script in \
  deploy-app.sh \
  prepare-rds-tls.sh \
  prepare-secrets.sh
do
  install -m 0750 \
    "$SOURCE_DIR/$script" \
    "/opt/cmm/deploy/$script"
done

install -m 0644 \
  "$SOURCE_DIR/cmm-app.service" \
  /etc/systemd/system/cmm-app.service

# 12. Create pinned release configuration

printf 'ECR_REGISTRY=%s\nIMAGE_TAG=%s\n' \
  "$ECR_REGISTRY" \
  "$IMAGE_TAG" \
  > "$WORK_DIR/release.env"

install -m 0600 \
  "$WORK_DIR/release.env" \
  /opt/cmm/release.env

# 13. Validate systemd service

systemd-analyze verify \
  /etc/systemd/system/cmm-app.service

systemctl daemon-reload

# 14. Run application preflight

bash /opt/cmm/deploy/deploy-app.sh --check

# 15. Deploy application

bash /opt/cmm/deploy/deploy-app.sh --deploy

# 16. Enable reboot recovery

systemctl enable cmm-app.service

systemctl is-enabled cmm-app.service

echo "CMM_BOOTSTRAP_SUCCESS RELEASE=$RELEASE_SHA"