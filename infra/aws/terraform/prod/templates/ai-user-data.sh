#!/bin/bash
# Option A bootstrap: Ollama on the Deep Learning Base OSS NVIDIA AMI (AL2023).
# The NVIDIA driver comes from the AMI. Ollama listens on 11434; only the APP SG may reach it.
set -Eeuo pipefail
umask 022
exec > >(tee -a /var/log/cmm-ai-bootstrap.log) 2>&1
trap 'echo "CMM_AI_BOOTSTRAP_FAILED line=$LINENO" >&2' ERR
echo "CMM_AI_BOOTSTRAP_START"

systemctl enable --now amazon-ssm-agent || echo "CMM_AI_SSM_AGENT_WARN" >&2
nvidia-smi --query-gpu=name,driver_version,memory.total --format=csv,noheader

dnf install -y zstd

WORK_DIR=$(mktemp -d /tmp/cmm-ai.XXXXXX)
trap 'rm -rf -- "$WORK_DIR"' EXIT

curl --fail --silent --show-error --location --retry 3 \
  --connect-timeout 10 --max-time 900 \
  "https://github.com/ollama/ollama/releases/download/${ollama_version}/ollama-linux-amd64.tar.zst" \
  -o "$WORK_DIR/ollama.tar.zst"
echo "${ollama_sha256}  $WORK_DIR/ollama.tar.zst" | sha256sum -c -

install -d -m 0755 /usr/local/lib/ollama
tar --zstd -xf "$WORK_DIR/ollama.tar.zst" -C /usr/local

id ollama >/dev/null 2>&1 || useradd --system --create-home --home-dir /var/lib/ollama --shell /sbin/nologin ollama
usermod -aG video,render ollama || usermod -aG video ollama || true

cat > /etc/systemd/system/ollama.service <<'UNIT'
[Unit]
Description=Ollama inference server
After=network-online.target
Wants=network-online.target

[Service]
User=ollama
Group=ollama
Environment=HOME=/var/lib/ollama
Environment=OLLAMA_HOST=0.0.0.0:11434
# Dedicated GPU: keep the model resident; the first load takes over a minute on T4.
Environment=OLLAMA_KEEP_ALIVE=-1
Environment=OLLAMA_CONTEXT_LENGTH=8192
Environment=OLLAMA_NUM_PARALLEL=${ollama_num_parallel}
Environment=OLLAMA_MAX_LOADED_MODELS=1
Environment=OLLAMA_NO_CLOUD=true
ExecStart=/usr/local/bin/ollama serve
Restart=always
RestartSec=5
NoNewPrivileges=true
ProtectSystem=full
PrivateTmp=true

[Install]
WantedBy=multi-user.target
UNIT

systemctl daemon-reload
systemctl enable --now ollama

for _ in $(seq 1 30); do
  curl --fail --silent --max-time 3 http://127.0.0.1:11434/api/version && break
  sleep 2
done

sudo -u ollama HOME=/var/lib/ollama /usr/local/bin/ollama pull "${ollama_model}"
curl --fail --silent --max-time 10 http://127.0.0.1:11434/api/tags

# Preload the model after every boot/restart so the backend's 25s read timeout is never
# spent on the cold load. num_ctx must match the backend (OLLAMA_NUM_CTX=8192).
install -d -m 0755 /usr/local/libexec
cat > /usr/local/libexec/ollama-warmup.sh <<'SCRIPT'
#!/bin/sh
set -eu
for i in $(seq 1 60); do
  curl -fsS -m 3 http://127.0.0.1:11434/api/version >/dev/null && break
  sleep 2
done
curl -fsS -m 840 -o /dev/null http://127.0.0.1:11434/api/generate   -d '{"model":"${ollama_model}","keep_alive":-1,"options":{"num_ctx":8192}}'
SCRIPT
chmod 0755 /usr/local/libexec/ollama-warmup.sh

cat > /etc/systemd/system/ollama-warmup.service <<'UNIT'
[Unit]
Description=Preload the Ollama model into GPU memory
After=ollama.service
Requires=ollama.service
PartOf=ollama.service

[Service]
Type=oneshot
User=ollama
TimeoutStartSec=900
ExecStart=/usr/local/libexec/ollama-warmup.sh

[Install]
WantedBy=ollama.service
UNIT

systemctl daemon-reload
systemctl enable ollama-warmup.service
systemctl start ollama-warmup.service

echo "CMM_AI_BOOTSTRAP_SUCCESS"
