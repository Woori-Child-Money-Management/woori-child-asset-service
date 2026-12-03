#!/usr/bin/env bash
set -Eeuo pipefail

if [[ $# -ne 2 ]]; then
  echo 'Usage: bash migrate.sh DOCKER_NETWORK FLYWAY_ENV_FILE' >&2
  exit 2
fi
network="$1"
env_file="$2"
script_dir="$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")" && pwd)"
[[ -r "$env_file" ]] || { echo 'Flyway env file is not readable.' >&2; exit 1; }
docker network inspect "$network" >/dev/null

# Dev/CI internal Docker network only. Production requires TLS configuration.
# Flyway CLI bundles MariaDB Connector/J; permitMysqlScheme enables MySQL URLs.
docker run --rm --network "$network" \
  --env-file "$env_file" \
  -e 'FLYWAY_URL=jdbc:mysql://mysql:3306/mock_mydata?permitMysqlScheme=true&allowPublicKeyRetrieval=true&useSSL=false' \
  -e 'FLYWAY_USER=mock_mydata_migrator' \
  -e 'FLYWAY_LOCATIONS=filesystem:/flyway/sql' \
  -e 'FLYWAY_SCHEMAS=mock_mydata' \
  -e 'FLYWAY_DEFAULT_SCHEMA=mock_mydata' \
  -e 'FLYWAY_CREATE_SCHEMAS=false' \
  -e 'FLYWAY_CLEAN_DISABLED=true' \
  -e 'FLYWAY_BASELINE_ON_MIGRATE=false' \
  -e 'FLYWAY_VALIDATE_ON_MIGRATE=true' \
  -e 'FLYWAY_VALIDATE_MIGRATION_NAMING=true' \
  -e 'FLYWAY_CONNECT_RETRIES=10' \
  --mount "type=bind,source=$script_dir/migration,target=/flyway/sql,readonly" \
  flyway/flyway:13.13.0 migrate
