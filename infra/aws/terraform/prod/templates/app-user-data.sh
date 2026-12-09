#!/bin/bash
set -Eeuo pipefail

umask 077

exec > >(tee -a /var/log/cmm-bootstrap.log) 2>&1

trap 'echo "CMM_BOOTSTRAP_FAILED line=$LINENO" >&2' ERR

echo "CMM_BOOTSTRAP_START"

# 1. Region from Terraform; successful release configuration comes from S3.

export AWS_DEFAULT_REGION="${aws_region}"
export AWS_PAGER=""

# 2. Install Docker

dnf install -y docker

systemctl enable --now docker

# 3. Install Docker Compose

COMPOSE_VERSION="v5.6.0"
WORK_DIR=$(mktemp -d /tmp/cmm-bootstrap.XXXXXX)
trap 'rm -rf -- "$WORK_DIR"' EXIT

install -d -m 0755 /usr/local/lib/docker/cli-plugins

curl --fail --silent --show-error \
  --location \
  --retry 3 \
  --connect-timeout 10 \
  --max-time 300 \
  "https://github.com/docker/compose/releases/download/$COMPOSE_VERSION/docker-compose-linux-x86_64" \
  -o "$WORK_DIR/docker-compose-linux-x86_64"

curl --fail --silent --show-error --location --retry 3 \
  --connect-timeout 10 --max-time 300 \
  "https://github.com/docker/compose/releases/download/$COMPOSE_VERSION/docker-compose-linux-x86_64.sha256" \
  -o "$WORK_DIR/docker-compose-linux-x86_64.sha256"
(cd "$WORK_DIR" && sha256sum -c docker-compose-linux-x86_64.sha256)
install -m 0755 "$WORK_DIR/docker-compose-linux-x86_64" \
  /usr/local/lib/docker/cli-plugins/docker-compose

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

# Trusted Terraform runner; release versions are resolved from current.json only.
# pending.json is deliberately ignored by replacement instances.
printf '%s' '${protocol_base64}' | base64 -d > "$WORK_DIR/release_protocol.py"
printf '%s' '${runtime_base64}' | base64 -d > "$WORK_DIR/release-runtime.py"
python3 "$WORK_DIR/release-runtime.py" bootstrap

echo "CMM_BOOTSTRAP_SUCCESS"
