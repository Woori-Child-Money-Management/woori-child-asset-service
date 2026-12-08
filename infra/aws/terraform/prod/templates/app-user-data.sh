#!/bin/bash
set -euo pipefail

exec > >(tee -a /var/log/cmm-bootstrap.log) 2>&1

echo "CMM_BOOTSTRAP_START"

# Install Docker
dnf install -y docker

systemctl enable --now docker

# Install Docker Compose
COMPOSE_VERSION="v5.6.0"

install -d /usr/local/lib/docker/cli-plugins

curl -fSL --retry 3 \
  "https://github.com/docker/compose/releases/download/$COMPOSE_VERSION/docker-compose-linux-x86_64" \
  -o /usr/local/lib/docker/cli-plugins/docker-compose

chmod 755 /usr/local/lib/docker/cli-plugins/docker-compose

# Enable SSM
systemctl enable --now amazon-ssm-agent

# Create application directories
install -d -m 755 /opt/cmm
install -d -m 755 /opt/cmm/deploy
install -d -m 700 /opt/cmm/secrets

# Verify installation
docker --version
docker compose version
systemctl is-active docker
systemctl is-active amazon-ssm-agent

echo "CMM_BOOTSTRAP_SUCCESS"