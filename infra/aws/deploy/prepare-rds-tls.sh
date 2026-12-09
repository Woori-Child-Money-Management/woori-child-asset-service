
#!/usr/bin/env bash
set -Eeuo pipefail

if [[ "$EUID" -ne 0 ]]; then
  echo "Run this script as root." >&2
  exit 1
fi

TLS_DIR="/opt/cmm/tls"
CA_URL="https://truststore.pki.rds.amazonaws.com/ap-northeast-2/ap-northeast-2-bundle.pem"

install -d -m 0755 "$TLS_DIR"

WORK_DIR=$(mktemp -d)
trap 'rm -rf "$WORK_DIR"' EXIT

curl --fail --silent --show-error \
  --location \
  --retry 3 \
  "$CA_URL" \
  -o "$WORK_DIR/rds-ca-bundle.pem"

# Keep a valid existing truststore when the CA input is unchanged. Rebuilding
# PKCS12 generates different bytes and must not cause an unrelated redeploy.
if [[ -s "$TLS_DIR/rds-truststore.p12" ]] \
   && cmp -s "$WORK_DIR/rds-ca-bundle.pem" "$TLS_DIR/rds-ca-bundle.pem"; then
  echo "CMM_RDS_TLS_REUSED"
  exit 0
fi

docker run --rm \
  --network none \
  --mount "type=bind,source=$WORK_DIR,target=/work" \
  --entrypoint bash \
  eclipse-temurin:21-jdk \
  -c '
    set -Eeuo pipefail

    cd /work

    awk "
      /BEGIN CERTIFICATE/ {
        n++
        file=sprintf(\"ca-%02d.pem\", n)
      }
      file != \"\" { print > file }
      /END CERTIFICATE/ {
        close(file)
        file=\"\"
      }
    " rds-ca-bundle.pem

    shopt -s nullglob
    certificates=(ca-*.pem)

    if (( ${#certificates[@]} == 0 )); then
      echo "No CA certificates found." >&2
      exit 1
    fi

    for cert in "${certificates[@]}"; do
      keytool -importcert \
        -noprompt \
        -alias "${cert%.pem}" \
        -file "$cert" \
        -keystore rds-truststore.p12 \
        -storetype PKCS12 \
        -storepass changeit
    done

    keytool -list \
      -keystore rds-truststore.p12 \
      -storetype PKCS12 \
      -storepass changeit
  '

install -m 0644 \
  "$WORK_DIR/rds-ca-bundle.pem" \
  "$TLS_DIR/rds-ca-bundle.pem"

install -m 0644 \
  "$WORK_DIR/rds-truststore.p12" \
  "$TLS_DIR/rds-truststore.p12"

echo "CMM_RDS_TLS_PREPARE_SUCCESS"
