#!/usr/bin/env bash
# Gera a CA e o certificado TLS de desenvolvimento em infra/certs (fora do Git).
# Uso: gerar-certificados.sh [--forcar]
set -euo pipefail
destino="$(cd "$(dirname "$0")/.." && pwd)/certs"
if [[ -f "$destino/servidor.crt" && "${1:-}" != "--forcar" ]]; then
  echo "Certificados já existem em $destino (use --forcar para recriar)."
  exit 0
fi
mkdir -p "$destino"
cd "$destino"

openssl req -x509 -newkey rsa:3072 -nodes -sha256 -days 825 \
  -keyout ca.key -out ca.crt -subj "/CN=Fluxo de Caixa CA local" \
  -addext "basicConstraints=critical,CA:TRUE" -addext "keyUsage=critical,keyCertSign,cRLSign" 2>/dev/null

openssl req -newkey rsa:2048 -nodes -sha256 -keyout servidor.key -out servidor.csr \
  -subj "/CN=localhost" 2>/dev/null
cat > servidor.ext <<'EXT'
basicConstraints=CA:FALSE
keyUsage=critical,digitalSignature,keyEncipherment
extendedKeyUsage=serverAuth
subjectAltName=DNS:localhost,DNS:keycloak,DNS:core-api,DNS:reports-api,DNS:frontend,IP:127.0.0.1
EXT
openssl x509 -req -in servidor.csr -CA ca.crt -CAkey ca.key -CAcreateserial \
  -days 397 -sha256 -extfile servidor.ext -out servidor.crt 2>/dev/null
rm -f servidor.csr servidor.ext ca.srl
chmod 600 ca.key
chmod 644 servidor.key # lida pelo usuário não root do contêiner do Keycloak
echo "Certificados gerados em $destino"
