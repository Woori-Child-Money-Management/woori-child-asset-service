#!/usr/bin/env bash
set -Eeuo pipefail

if [[ "$EUID" -ne 0 ]]; then
  echo "Run this script as root." >&2
  exit 1
fi

umask 077

export AWS_DEFAULT_REGION="ap-northeast-2"
export AWS_PAGER=""

DEPLOY_DIR="/opt/cmm/deploy"
RELEASE_FILE="/opt/cmm/release.env"
COMPOSE_FILE="$DEPLOY_DIR/compose.aws.yml"
PROJECT_NAME="cmm-prod"

MODE="${1:---deploy}"

case "$MODE" in
  --check|--deploy|--resume)
    ;;
  *)
    echo "Usage: $0 [--check|--deploy|--resume]" >&2
    exit 1
    ;;
esac

echo "CMM_APP_MODE=$MODE"

exec 9>/run/lock/cmm-app-deploy.lock

if ! flock -n 9; then
  echo "Another deployment is running." >&2
  exit 1
fi

trap 'echo "CMM_APP_DEPLOY_FAILED line=$LINENO" >&2' ERR

echo "CMM_APP_DEPLOY_START"

# 1. Validate required commands

for cmd in aws docker curl python3 flock; do
  command -v "$cmd" >/dev/null
done

docker info >/dev/null
docker compose version

# 2. Validate release configuration

if [[ ! -f "$RELEASE_FILE" ]]; then
  echo "Release configuration not found." >&2
  exit 1
fi

if [[ "$(stat -c '%u:%a' "$RELEASE_FILE")" != "0:600" ]]; then
  echo "Invalid release file ownership or permissions." >&2
  exit 1
fi

export ECR_REGISTRY
export IMAGE_TAG

ECR_REGISTRY=$(sed -n 's/^ECR_REGISTRY=//p' "$RELEASE_FILE")
IMAGE_TAG=$(sed -n 's/^IMAGE_TAG=//p' "$RELEASE_FILE")

if [[ ! "$ECR_REGISTRY" =~ ^[0-9]{12}\.dkr\.ecr\.ap-northeast-2\.amazonaws\.com$ ]]; then
  echo "Invalid ECR registry." >&2
  exit 1
fi

if [[ ! "$IMAGE_TAG" =~ ^[a-f0-9]{40}$ ]]; then
  echo "Invalid image commit SHA." >&2
  exit 1
fi

echo "RELEASE=$IMAGE_TAG"

# 3. Validate deployment files

for file in \
  compose.aws.yml \
  prepare-rds-tls.sh \
  prepare-secrets.sh
do
  test -f "$DEPLOY_DIR/$file"
done

bash -n "$DEPLOY_DIR/prepare-rds-tls.sh"
bash -n "$DEPLOY_DIR/prepare-secrets.sh"

compose() {
  docker compose \
    -p "$PROJECT_NAME" \
    -f "$COMPOSE_FILE" "$@"
}

compose config --no-env-resolution --quiet

if [[ "$MODE" == "--check" ]]; then
  echo "CMM_APP_DEPLOY_CHECK_SUCCESS"
  exit 0
fi

# 4. Prepare release images and configuration

if [[ "$MODE" == "--deploy" ]]; then

  echo "CMM_ECR_PULL_START"

  (
    trap 'docker logout "$ECR_REGISTRY" >/dev/null 2>&1 || true' EXIT

    aws ecr get-login-password \
      --region "$AWS_DEFAULT_REGION" \
      | docker login \
        --username AWS \
        --password-stdin "$ECR_REGISTRY"

    for repo in \
      cmm-prod-backend \
      cmm-prod-frontend \
      cmm-prod-mock-finance
    do
      docker pull "$ECR_REGISTRY/$repo:$IMAGE_TAG"
    done
  )

  echo "CMM_ECR_PULL_SUCCESS"

  # Prepare RDS TLS certificates

  bash "$DEPLOY_DIR/prepare-rds-tls.sh"

  # Prepare application secrets

  bash "$DEPLOY_DIR/prepare-secrets.sh"

else

  echo "CMM_APP_RESUME_START"

fi

# 5. Verify required local images

for repo in \
  cmm-prod-backend \
  cmm-prod-frontend \
  cmm-prod-mock-finance
do
  docker image inspect \
    "$ECR_REGISTRY/$repo:$IMAGE_TAG" >/dev/null
done

echo "CMM_LOCAL_IMAGES_CHECK_SUCCESS"

# 6. Verify TLS and secret files

test -s /opt/cmm/tls/rds-ca-bundle.pem
test -s /opt/cmm/tls/rds-truststore.p12

for file in \
  /opt/cmm/secrets/backend.env \
  /opt/cmm/secrets/mock-finance.env
do
  test -s "$file"

  if [[ "$(stat -c '%u:%a' "$file")" != "0:600" ]]; then
    echo "Invalid secret file permissions." >&2
    exit 1
  fi
done

echo "CMM_LOCAL_CONFIGURATION_CHECK_SUCCESS"

# 7. Validate and start services

compose config --quiet

# Verify initialization settings before starting containers

compose config --no-env-resolution --format json | python3 -c '
import json
import sys

config = json.load(sys.stdin)
env = config["services"]["backend"]["environment"]

required = [
    "SPRING_FLYWAY_ENABLED",
    "DEMO_DATA_INITIALIZE",
    "DEMO_LEGACY_FIXTURES_ENABLED",
    "DEMO_PASSWORD_INITIALIZE",
]

for key in required:
    if str(env.get(key)).lower() != "false":
        print(f"Unsafe initialization setting: {key}", file=sys.stderr)
        sys.exit(1)

print("CMM_INITIALIZATION_GUARD_SUCCESS")
'

echo "CMM_COMPOSE_UP_START"

compose up -d --no-build --pull never

# 8. Verify application readiness

http_status() {
  curl --silent --show-error \
    --connect-timeout 3 \
    --max-time 5 \
    --output /dev/null \
    --write-out '%{http_code}' \
    "$1" 2>/dev/null || true
}

containers_running() {
  local service
  local cid
  local state

  for service in frontend backend mock-finance; do
    cid=$(compose ps -q "$service")

    [[ -n "$cid" ]] || return 1

    state=$(docker inspect \
      --format '{{.State.Status}}' "$cid")

    [[ "$state" == "running" ]] || return 1
  done
}

READY=false

for attempt in $(seq 1 60); do
  NGINX_STATUS=$(http_status \
    "http://127.0.0.1/healthz")

  CSRF_STATUS=$(http_status \
    "http://127.0.0.1/api/v1/auth/csrf")

  AUTH_STATUS=$(http_status \
    "http://127.0.0.1/api/v1/me")

  if [[ "$NGINX_STATUS" == "200" \
     && "$CSRF_STATUS" == "200" \
     && "$AUTH_STATUS" == "401" ]] \
     && containers_running; then

    READY=true
    break
  fi

  echo "Waiting for application: $attempt/60"

  sleep 5
done

if [[ "$READY" != "true" ]]; then
  echo "CMM_APP_HEALTH_CHECK_FAILED" >&2
  compose ps
  exit 1
fi

# 9. Verify initialization is disabled

BACKEND_ID=$(compose ps -q backend)

for key in \
  SPRING_FLYWAY_ENABLED \
  DEMO_DATA_INITIALIZE \
  DEMO_LEGACY_FIXTURES_ENABLED \
  DEMO_PASSWORD_INITIALIZE
do
  value=$(docker exec "$BACKEND_ID" printenv "$key")

  if [[ "$value" != "false" ]]; then
    echo "Unexpected initialization setting: $key" >&2
    exit 1
  fi
done

compose ps

echo "CMM_APP_DEPLOY_SUCCESS RELEASE=$IMAGE_TAG"