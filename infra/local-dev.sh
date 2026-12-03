#!/usr/bin/env bash
# Run one service per terminal. Existing local data is preserved.
set -Eeuo pipefail
repo_dir="$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")/.." && pwd)"
[[ -r "$repo_dir/.env" ]] || { echo 'Create the local .env first.' >&2; exit 1; }
set -a
source "$repo_dir/.env"
set +a

case "${1:-}" in
  mysql)
    mysql_bin_dir="${MYSQL_BIN_DIR:-/opt/homebrew/opt/mysql@8.4/bin}"
    data_dir="$repo_dir/mysql-data/instance-84"
    [[ -d "$data_dir/mysql" ]] || { echo 'The project MySQL instance has not been initialized.' >&2; exit 1; }
    exec "$mysql_bin_dir/mysqld" --no-defaults --datadir="$data_dir" \
      --bind-address=127.0.0.1 --port="${DB_PORT:-3307}" \
      --socket=/private/tmp/woori-child-asset-mysql.sock \
      --pid-file="$repo_dir/mysql-data/mysql.pid" --mysqlx=OFF \
      --character-set-server=utf8mb4 --collation-server=utf8mb4_0900_ai_ci \
      --default-time-zone=+00:00 --log-error="$repo_dir/mysql-data/mysql.log"
    ;;
  backend|mock|migrate-mock)
    cd "$repo_dir/backend"
    case "$1" in
      backend) exec bash ./gradlew bootRun ;;
      mock) exec bash ./gradlew runMockMyData ;;
      migrate-mock) exec bash ./gradlew migrateMockMyData ;;
    esac
    ;;
  frontend)
    cd "$repo_dir/frontend"
    exec npm run dev -- --host 127.0.0.1
    ;;
  *) echo 'Usage: bash infra/local-dev.sh {mysql|migrate-mock|mock|backend|frontend}' >&2; exit 2 ;;
esac
