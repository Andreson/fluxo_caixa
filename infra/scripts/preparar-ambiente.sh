#!/usr/bin/env bash
# Prepara o ambiente local: infra/.env com senhas aleatórias, certificados e definições do RabbitMQ.
# Pode ser repetido: só cria o que falta, sem trocar senhas nem certificados existentes.
set -euo pipefail
infra="$(cd "$(dirname "$0")/.." && pwd)"
umask 077

touch "$infra/.env"
while IFS= read -r linha; do
  [[ "$linha" == [A-Z]*=* ]] || continue
  grep -q "^${linha%%=*}=" "$infra/.env" && continue
  [[ "$linha" == *= ]] && linha+="$(openssl rand -hex 16)"
  echo "$linha" >> "$infra/.env"
  echo "Variável criada em infra/.env: ${linha%%=*}"
done < "$infra/.env.example"
umask 022
"$infra/scripts/gerar-certificados.sh"

set -a; . "$infra/.env"; set +a
mkdir -p "$infra/rabbitmq/gerado"
sed -e "s/__RABBITMQ_ADMIN_PASSWORD__/$RABBITMQ_ADMIN_PASSWORD/" \
    -e "s/__OUTBOX_RELAY_RABBITMQ_PASSWORD__/$OUTBOX_RELAY_RABBITMQ_PASSWORD/" \
    -e "s/__CONSOLIDATION_RABBITMQ_PASSWORD__/$CONSOLIDATION_RABBITMQ_PASSWORD/" \
    "$infra/rabbitmq/definitions.json" > "$infra/rabbitmq/gerado/definitions.json"
echo "Pronto. Suba com: docker compose -f infra/docker-compose.yml up -d --wait"
