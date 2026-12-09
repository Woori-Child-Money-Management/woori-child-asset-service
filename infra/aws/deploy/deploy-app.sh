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

# 1. Prevent concurrent deployments

exec 9>/run/lock/cmm-app-deploy.lock

if ! flock -n 9; then
  echo "Another deployment is running." >&2
  exit 1
fi

trap 'echo "CMM_APP_DEPLOY_FAILED line=$LINENO" >&2' ERR

echo "CMM_APP_DEPLOY_START"

# 2. Validate required commands

for cmd in aws docker curl python3 flock stat sed grep sha256sum seq; do
  command -v "$cmd" >/dev/null
done

docker info >/dev/null
docker compose version

# 3. Validate release configuration

if [[ ! -f "$RELEASE_FILE" ]]; then
  echo "Release configuration not found." >&2
  exit 1
fi

if [[ "$(stat -c '%u:%a' "$RELEASE_FILE")" != "0:600" ]]; then
  echo "Invalid release file ownership or permissions." >&2
  exit 1
fi

read_release_value() {
  sed -n "s/^$1=//p" "$RELEASE_FILE"
}

ECR_REGISTRY=$(read_release_value ECR_REGISTRY)
IMAGE_TAG=$(read_release_value IMAGE_TAG)

BACKEND_IMAGE_TAG=$(read_release_value BACKEND_IMAGE_TAG)
FRONTEND_IMAGE_TAG=$(read_release_value FRONTEND_IMAGE_TAG)
MOCK_FINANCE_IMAGE_TAG=$(read_release_value MOCK_FINANCE_IMAGE_TAG)

# Backward compatibility with existing releases

BACKEND_IMAGE_TAG="${BACKEND_IMAGE_TAG:-$IMAGE_TAG}"
FRONTEND_IMAGE_TAG="${FRONTEND_IMAGE_TAG:-$IMAGE_TAG}"
MOCK_FINANCE_IMAGE_TAG="${MOCK_FINANCE_IMAGE_TAG:-$IMAGE_TAG}"

if [[ ! "$ECR_REGISTRY" =~ ^[0-9]{12}\.dkr\.ecr\.ap-northeast-2\.amazonaws\.com$ ]]; then
  echo "Invalid ECR registry." >&2
  exit 1
fi

validate_image_tag() {
  local service="$1"
  local tag="$2"

  if [[ ! "$tag" =~ ^[a-f0-9]{40}$ ]]; then
    echo "Invalid image tag: $service" >&2
    exit 1
  fi
}

validate_image_tag backend "$BACKEND_IMAGE_TAG"
validate_image_tag frontend "$FRONTEND_IMAGE_TAG"
validate_image_tag mock-finance "$MOCK_FINANCE_IMAGE_TAG"

export ECR_REGISTRY
export IMAGE_TAG
export BACKEND_IMAGE_TAG
export FRONTEND_IMAGE_TAG
export MOCK_FINANCE_IMAGE_TAG

echo "BACKEND_IMAGE_TAG=$BACKEND_IMAGE_TAG"
echo "FRONTEND_IMAGE_TAG=$FRONTEND_IMAGE_TAG"
echo "MOCK_FINANCE_IMAGE_TAG=$MOCK_FINANCE_IMAGE_TAG"

SERVICES=(backend frontend mock-finance)

declare -A IMAGES=(
  [backend]="$ECR_REGISTRY/cmm-prod-backend:$BACKEND_IMAGE_TAG"
  [frontend]="$ECR_REGISTRY/cmm-prod-frontend:$FRONTEND_IMAGE_TAG"
  [mock-finance]="$ECR_REGISTRY/cmm-prod-mock-finance:$MOCK_FINANCE_IMAGE_TAG"
)

declare -A DIGESTS=(
  [backend]="$(read_release_value BACKEND_IMAGE_DIGEST)"
  [frontend]="$(read_release_value FRONTEND_IMAGE_DIGEST)"
  [mock-finance]="$(read_release_value MOCK_FINANCE_IMAGE_DIGEST)"
)

for service in "${SERVICES[@]}"; do
  digest="${DIGESTS[$service]}"
  if [[ -n "$digest" && ! "$digest" =~ ^sha256:[a-f0-9]{64}$ ]]; then
    echo "Invalid image digest: $service" >&2
    exit 1
  fi
done

# 4. Validate deployment files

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
    --env-file "$RELEASE_FILE" \
    -p "$PROJECT_NAME" \
    -f "$COMPOSE_FILE" "$@"
}

compose config --no-env-resolution --quiet

# 5. Verify initialization safety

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

if [[ "$MODE" == "--check" ]]; then
  echo "CMM_APP_DEPLOY_CHECK_SUCCESS"
  exit 0
fi

# 6. Prepare required release images

if [[ "$MODE" == "--deploy" ]]; then

  MISSING_IMAGES=()

  for service in "${SERVICES[@]}"; do
    image="${IMAGES[$service]}"

    if docker image inspect "$image" >/dev/null 2>&1; then
      echo "CMM_IMAGE_REUSE: $service"
    else
      echo "CMM_IMAGE_PULL_REQUIRED: $service"
      MISSING_IMAGES+=("$image")
    fi
  done

  if [[ "${#MISSING_IMAGES[@]}" -gt 0 ]]; then

    echo "CMM_ECR_PULL_START"

    (
      trap 'docker logout "$ECR_REGISTRY" >/dev/null 2>&1 || true' EXIT

      aws ecr get-login-password \
        --region "$AWS_DEFAULT_REGION" \
        | docker login \
          --username AWS \
          --password-stdin "$ECR_REGISTRY"

      for image in "${MISSING_IMAGES[@]}"; do
        docker pull "$image"
      done
    )

    echo "CMM_ECR_PULL_SUCCESS"

  else
    echo "CMM_ECR_PULL_SKIPPED"
  fi

  TLS_BEFORE=$(sha256sum /opt/cmm/tls/rds-truststore.p12 2>/dev/null || true)

  # Prepare RDS TLS certificates

  bash "$DEPLOY_DIR/prepare-rds-tls.sh"

  # Prepare application secrets

  bash "$DEPLOY_DIR/prepare-secrets.sh"

  TLS_AFTER=$(sha256sum /opt/cmm/tls/rds-truststore.p12)

else

  echo "CMM_APP_RESUME_START"

fi

# 7. Verify required local images

for service in "${SERVICES[@]}"; do
  docker image inspect "${IMAGES[$service]}" >/dev/null
  if [[ -n "${DIGESTS[$service]}" ]]; then
    expected="$ECR_REGISTRY/cmm-prod-$service@${DIGESTS[$service]}"
    if ! docker image inspect --format '{{range .RepoDigests}}{{println .}}{{end}}' \
        "${IMAGES[$service]}" | grep -Fxq "$expected"; then
      echo "CMM_IMAGE_DIGEST_MISMATCH: $service" >&2
      exit 1
    fi
  fi
done

echo "CMM_LOCAL_IMAGES_CHECK_SUCCESS"

# 8. Verify TLS and secret files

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

# 9. Validate and reconcile containers

compose config --quiet

echo "CMM_COMPOSE_UP_START"

compose up -d --no-build --pull never

if [[ "$MODE" == "--deploy" && "$TLS_BEFORE" != "$TLS_AFTER" ]]; then
  echo "CMM_TLS_CHANGED: recreating backend and mock-finance"
  compose up -d --no-deps --no-build --pull never --force-recreate mock-finance backend
fi

# 10. Verify application readiness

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

  for service in "${SERVICES[@]}"; do
    cid=$(compose ps -q "$service") || return 1

    [[ -n "$cid" ]] || return 1

    state=$(docker inspect \
      --format '{{.State.Status}}' "$cid") || return 1

    [[ "$state" == "running" ]] || return 1
  done
}

READY=false

for attempt in $(seq 1 60); do

  NGINX_STATUS=$(http_status \
    "http://127.0.0.1/healthz")

  API_STATUS=$(http_status \
    "http://127.0.0.1/api/health")

  CSRF_STATUS=$(http_status \
    "http://127.0.0.1/api/v1/auth/csrf")

  AUTH_STATUS=$(http_status \
    "http://127.0.0.1/api/v1/me")

  if [[ "$NGINX_STATUS" == "200" \
     && "$API_STATUS" == "200" \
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

# 11. Verify running image versions

for service in "${SERVICES[@]}"; do

  cid=$(compose ps -q "$service")

  expected_image_id=$(docker image inspect \
    --format '{{.Id}}' "${IMAGES[$service]}")

  actual_image_id=$(docker inspect \
    --format '{{.Image}}' "$cid")

  if [[ "$expected_image_id" != "$actual_image_id" ]]; then
    echo "CMM_IMAGE_VERSION_MISMATCH: $service" >&2
    exit 1
  fi

  echo "CMM_IMAGE_VERSION_VERIFIED: $service"

done

# 12. Verify initialization is disabled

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

echo "CMM_APP_DEPLOY_SUCCESS"
