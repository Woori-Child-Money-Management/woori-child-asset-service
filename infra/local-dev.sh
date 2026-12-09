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
  ollama|pull-model)
    export OLLAMA_HOST=127.0.0.1:11434
    export OLLAMA_MODELS="${OLLAMA_MODELS:-$repo_dir/mysql-data/ollama-models}"
    export OLLAMA_NUM_PARALLEL=1
    export OLLAMA_MAX_LOADED_MODELS=1
    export OLLAMA_CONTEXT_LENGTH="${OLLAMA_NUM_CTX:-8192}"
    if [[ "$1" == ollama ]]; then exec ollama serve; fi
    exec ollama pull "${OLLAMA_MODEL:-qwen3.5:9b-q4_K_M}"
    ;;
  backend|mock|migrate-mock)
    cd "$repo_dir/backend"
    case "$1" in
      backend) exec bash ./gradlew bootRun ;;
      mock)
        bash ./gradlew migrateMockMyData
        exec bash ./gradlew runMockMyData
        ;;
      migrate-mock) exec bash ./gradlew migrateMockMyData ;;
    esac
    ;;
  frontend)
    cd "$repo_dir/frontend"
    exec npm run dev -- --host 127.0.0.1
    ;;
  *) echo 'Usage: bash infra/local-dev.sh {mysql|migrate-mock|mock|ollama|pull-model|backend|frontend}' >&2; exit 2 ;;
esac
