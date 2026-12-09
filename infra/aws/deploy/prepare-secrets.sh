
#!/usr/bin/env bash
set -Eeuo pipefail

if [[ "$EUID" -ne 0 ]]; then
  echo "Run this script as root." >&2
  exit 1
fi

umask 077

export AWS_DEFAULT_REGION="ap-northeast-2"
export AWS_PAGER=""

install -d -m 0700 /opt/cmm/secrets

python3 <<'PY'
import base64
import json
import os
import re
import subprocess
import tempfile
from pathlib import Path

secret_dir = Path("/opt/cmm/secrets")

def get_secret(name):
    result = subprocess.check_output(
        [
            "aws", "secretsmanager", "get-secret-value",
            "--secret-id", name,
            "--query", "SecretString",
            "--output", "text",
            "--no-cli-pager"
        ],
        text=True
    )
    return json.loads(result)

def get_optional_secret(name):
    # Optional secrets may not exist yet, or the role may not be granted yet.
    # Both mean "absent": the backend then refuses LLM_PROVIDER=openai at startup.
    # Other errors fail the deployment. AWS CLI error text is not printed.
    result = subprocess.run(
        [
            "aws", "secretsmanager", "get-secret-value",
            "--secret-id", name,
            "--query", "SecretString",
            "--output", "text",
            "--no-cli-pager"
        ],
        text=True,
        capture_output=True
    )
    if result.returncode == 0:
        return json.loads(result.stdout)
    if "ResourceNotFoundException" in result.stderr or "AccessDeniedException" in result.stderr:
        print(f"CMM_OPTIONAL_SECRET_ABSENT {name}")
        return None
    raise RuntimeError(f"Could not read optional secret {name}.")

db = get_secret("cmm/prod/db/app")
auth = get_secret("cmm/prod/auth/jwt")
# External LLM key for LLM_PROVIDER=openai. Absent until approved; the backend
# refuses to start with openai selected and no key, so nothing falls back silently.
llm = get_optional_secret("cmm/prod/ai/openai")

host = str(db["host"])
port = int(db["port"])
username = db["username"]
password = db["password"]
jwt_secret = auth["JWT_SECRET"]

if not re.fullmatch(
    r"[a-zA-Z0-9.-]+\.rds\.amazonaws\.com", host
):
    raise ValueError("Unexpected RDS hostname.")

if port != 3306:
    raise ValueError("Unexpected RDS port.")

if username != "cmm_app":
    raise ValueError("Unexpected database account.")

if len(base64.b64decode(jwt_secret, validate=True)) < 32:
    raise ValueError("JWT signing key is too short.")

openai_api_key = None
if llm is not None:
    openai_api_key = llm["OPENAI_API_KEY"]
    if not re.fullmatch(r"sk-[A-Za-z0-9_-]{20,}", openai_api_key):
        raise ValueError("Unexpected OpenAI API key format.")

tls_options = (
    "sslMode=VERIFY_IDENTITY"
    "&trustCertificateKeyStoreUrl=file:/run/cmm/tls/rds-truststore.p12"
    "&trustCertificateKeyStoreType=PKCS12"
    "&trustCertificateKeyStorePassword=changeit"
    "&fallbackToSystemTrustStore=false"
    "&connectionTimeZone=UTC"
    "&forceConnectionTimeZoneToSession=true"
)

def jdbc_url(schema):
    return f"jdbc:mysql://{host}:{port}/{schema}?{tls_options}"

def write_env(filename, values):
    fd, temp_path = tempfile.mkstemp(dir=secret_dir)

    try:
        with os.fdopen(fd, "w") as file:
            for key, value in values.items():
                value = str(value)

                if "\n" in value or "\r" in value or "\x00" in value:
                    raise ValueError(f"Invalid environment value: {key}")

                file.write(f"{key}={value}\n")

        os.chmod(temp_path, 0o600)
        os.replace(temp_path, secret_dir / filename)

    finally:
        if os.path.exists(temp_path):
            os.unlink(temp_path)

backend_env = {
    "DB_HOST": host,
    "DB_PORT": port,
    "DB_NAME": "woori_child_asset",
    "DB_USERNAME": username,
    "DB_PASSWORD": password,
    "SPRING_DATASOURCE_URL": jdbc_url("woori_child_asset"),
    "JWT_SECRET": jwt_secret,
    "AUTH_COOKIE_SECURE": "true",
    "MOCK_MYDATA_BASEURL": "http://mock-finance:8081",
}
if openai_api_key is not None:
    backend_env["OPENAI_API_KEY"] = openai_api_key

write_env("backend.env", backend_env)

write_env("mock-finance.env", {
    "MOCK_DB_URL": jdbc_url("mock_mydata"),
    "MOCK_DB_USER": username,
    "MOCK_DB_PASSWORD": password,
})

print("CMM_SECRET_PREPARE_SUCCESS")
PY
