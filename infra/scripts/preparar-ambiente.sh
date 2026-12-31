#!/usr/bin/env bash
# Prepara o ambiente local: infra/.env com senhas aleatórias, certificados e definições do RabbitMQ.
# Pode ser repetido: não troca senhas nem certificados existentes.
set -euo pipefail
infra="$(cd "$(dirname "$0")/.." && pwd)"
umask 077

if [[ ! -f "$infra/.env" ]]; then
  while IFS= read -r linha; do
    if [[ "$linha" == *= ]]; then echo "$linha$(openssl rand -hex 16)"; fi
  done < "$infra/.env.example" > "$infra/.env"
  echo "Senhas geradas em $infra/.env"
fi
umask 022
"$infra/scripts/gerar-certificados.sh"

set -a; . "$infra/.env"; set +a
mkdir -p "$infra/rabbitmq/gerado"
sed -e "s/__RABBITMQ_ADMIN_PASSWORD__/$RABBITMQ_ADMIN_PASSWORD/" \
    -e "s/__OUTBOX_RELAY_RABBITMQ_PASSWORD__/$OUTBOX_RELAY_RABBITMQ_PASSWORD/" \
    -e "s/__CONSOLIDATION_RABBITMQ_PASSWORD__/$CONSOLIDATION_RABBITMQ_PASSWORD/" \
    "$infra/rabbitmq/definitions.json" > "$infra/rabbitmq/gerado/definitions.json"
echo "Pronto. Suba com: docker compose -f infra/docker-compose.yml up -d --wait"
