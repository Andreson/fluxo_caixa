#!/usr/bin/env bash
# Sobe as aplicações em um cluster kind, com os bancos, a mensageria e o Keycloak do Compose.
# Uso: k8s-local.sh [subir|remover]. As imagens vêm do Compose (docker compose --profile apps build).
# Abre em https://localhost:5173, a mesma porta do Compose e do Vite: pare um antes de usar o outro.
set -euo pipefail
infra="$(cd "$(dirname "$0")/.." && pwd)"
apps=(core-api producer-outbox-relay consumer-consolidation-data reports-api frontend)
# Contexto explícito: nunca aplica em outro cluster configurado na máquina.
k() { kubectl --context kind-fluxo-caixa "$@"; }

case "${1:-subir}" in
  remover) exec kind delete cluster --name fluxo-caixa ;;
  subir) ;;
  *) echo "Uso: $0 [subir|remover]" >&2; exit 2 ;;
esac

docker compose -f "$infra/docker-compose.yml" up -d --wait
if ! kind get clusters 2>/dev/null | grep -qx fluxo-caixa; then
  kind create cluster --config "$infra/k8s/overlays/local/kind.yaml" --wait 90s
fi

for app in "${apps[@]}"; do docker tag "fluxo-caixa/$app:latest" "fluxo-caixa/$app:local"; done
kind load docker-image --name fluxo-caixa $(printf 'fluxo-caixa/%s:local ' "${apps[@]}")

set -a; . "$infra/.env"; set +a
k apply -f "$infra/k8s/base/namespace.yaml"
k create namespace traefik --dry-run=client -o yaml | k apply -f -
aplicar() { k "$@" --dry-run=client -o yaml | k apply -f - ; }
# As senhas vão pela entrada padrão, e não na linha de comando, que outros processos podem ler.
segredo() { aplicar create secret generic "$1" -n fluxo-caixa --from-env-file=/dev/stdin; }

segredo core-api <<FIM
CORE_API_DB_PASSWORD=$CORE_API_DB_PASSWORD
CORE_MIGRACAO_PASSWORD=$CORE_MIGRACAO_PASSWORD
FIM
segredo producer-outbox-relay <<FIM
OUTBOX_RELAY_DB_PASSWORD=$OUTBOX_RELAY_DB_PASSWORD
OUTBOX_CDC_DB_PASSWORD=$OUTBOX_CDC_DB_PASSWORD
OUTBOX_RELAY_RABBITMQ_PASSWORD=$OUTBOX_RELAY_RABBITMQ_PASSWORD
FIM
segredo consumer-consolidation-data <<FIM
CONSOLIDATION_MONGO_URI=mongodb://consolidation:$CONSOLIDATION_MONGO_PASSWORD@mongo:27017/fluxo_caixa?replicaSet=rs0&serverSelectionTimeoutMS=3000&connectTimeoutMS=3000&socketTimeoutMS=10000
CONSOLIDATION_RABBITMQ_PASSWORD=$CONSOLIDATION_RABBITMQ_PASSWORD
FIM
segredo reports-api <<FIM
REPORTS_MONGO_URI=mongodb://reports:$REPORTS_MONGO_PASSWORD@mongo:27017/fluxo_caixa?replicaSet=rs0&serverSelectionTimeoutMS=2000&connectTimeoutMS=2000&socketTimeoutMS=5000
REDIS_PASSWORD=$REDIS_PASSWORD
APP_ARMAZENAMENTO_SENHA=$MINIO_ROOT_PASSWORD
FIM
for nome in core-api-tls reports-api-tls frontend-tls borda-tls; do
  aplicar create secret tls "$nome" -n fluxo-caixa --cert="$infra/certs/servidor.crt" --key="$infra/certs/servidor.key"
done
aplicar create configmap idp-ca -n fluxo-caixa --from-file=ca.crt="$infra/certs/ca.crt"
aplicar create configmap ca-interna -n traefik --from-file=ca.crt="$infra/certs/ca.crt"

k apply -k "$infra/k8s/overlays/local"
k -n traefik rollout status deployment/traefik --timeout=120s
for app in "${apps[@]}"; do k -n fluxo-caixa rollout status "deployment/$app" --timeout=180s; done
echo "Pronto: https://localhost:5173"
