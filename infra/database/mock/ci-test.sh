#!/usr/bin/env bash
set -Eeuo pipefail
umask 077
script_dir="$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")" && pwd)"
network="cmm-mock-ci-${GITHUB_RUN_ID:-$$}-${GITHUB_RUN_ATTEMPT:-1}"
db="${network}-mysql"
tmp="$(mktemp -d)"
cleanup() {
  rc=$?
  if (( rc != 0 )); then docker logs --tail 100 "$db" >&2 || true; fi
  docker rm -f -v "$db" >/dev/null 2>&1 || true
  docker network rm "$network" >/dev/null 2>&1 || true
  rm -rf -- "$tmp"
}
trap cleanup EXIT
password="$(openssl rand -hex 24)"
root_password="$(openssl rand -hex 24)"
printf 'FLYWAY_PASSWORD=%s\n' "$password" > "$tmp/flyway.env"
if [[ "${GITHUB_ACTIONS:-}" == true ]]; then
  printf '::add-mask::%s\n' "$password" "$root_password"
fi
docker network create --internal "$network" >/dev/null
docker run -d --name "$db" --network "$network" --network-alias mysql \
  -e MYSQL_DATABASE=mock_mydata \
  -e MYSQL_USER=mock_mydata_migrator \
  -e MYSQL_PASSWORD="$password" \
  -e MYSQL_ROOT_PASSWORD="$root_password" \
  mysql:8.4 --character-set-server=utf8mb4 --collation-server=utf8mb4_0900_ai_ci >/dev/null
ready=0
for ((i=0; i<60; i++)); do
  if docker exec "$db" sh -c 'MYSQL_PWD="$MYSQL_PASSWORD" mysql --protocol=TCP -h 127.0.0.1 -u "$MYSQL_USER" "$MYSQL_DATABASE" -e "SELECT 1"' >/dev/null 2>&1; then
    ready=1
    break
  fi
  sleep 2
done
[[ "$ready" == 1 ]] || { echo 'MySQL did not become ready.' >&2; exit 1; }

query() {
  docker exec -i "$db" sh -c 'MYSQL_PWD="$MYSQL_PASSWORD" mysql --protocol=TCP -h 127.0.0.1 -u "$MYSQL_USER" "$MYSQL_DATABASE" --batch --skip-column-names'
}
# First run creates schema and seeds. Second run must be a no-op.
bash "$script_dir/migrate.sh" "$network" "$tmp/flyway.env"
query < "$script_dir/verify-initial.sql" > "$tmp/first.tsv"
bash "$script_dir/migrate.sh" "$network" "$tmp/flyway.env"
query < "$script_dir/verify-initial.sql" > "$tmp/second.tsv"
cat "$tmp/first.tsv"
diff -u "$tmp/first.tsv" "$tmp/second.tsv"
printf '%s\t%s\n' \
  business_tables 8 foreign_keys 9 successful_initial_migrations 2 failed_migrations 0 \
  mock_subjects 2 mock_institutions 2 mock_bank_accounts 2 mock_bank_transactions 42 \
  mock_cards 1 mock_card_statements 6 mock_card_statement_items 12 mock_month_coverage 18 \
  available_months 18 successful_migrations 4 asset_number_columns 2 statement_paid_out_columns 1 > "$tmp/expected.tsv"
diff -u "$tmp/expected.tsv" "$tmp/second.tsv"
echo 'Mock DB migration and repeated-deployment checks passed.'
