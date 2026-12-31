#!/usr/bin/env bash
# Executa os quatro serviços Java na máquina local, contra os serviços do Compose. Ctrl+C encerra todos.
# Os logs ficam em backend/{modulo}/target/{modulo}.log.
set -euo pipefail
raiz="$(cd "$(dirname "$0")/../.." && pwd)"
set -a; . "$raiz/infra/.env"; set +a
export SPRING_PROFILES_ACTIVE=local
export TLS_CERTIFICADO="file:$raiz/infra/certs/servidor.crt"
export TLS_CHAVE="file:$raiz/infra/certs/servidor.key"
export TLS_CA="file:$raiz/infra/certs/ca.crt"
mvn -q -f "$raiz/backend/pom.xml" package -DskipTests

pids=()
trap 'kill "${pids[@]}" 2>/dev/null || true; wait' EXIT
trap 'exit 130' INT TERM
# O segundo valor é a porta interna de saúde.
for servico in core-api:9081 consumer-outbox-relay:9082 consumer-consolidation-data:9083 reports-api:9084; do
  modulo="${servico%%:*}" porta="${servico##*:}"
  if curl -s -o /dev/null "http://localhost:$porta/actuator/health"; then
    echo "A porta $porta já está em uso: encerre o $modulo em execução." >&2; exit 1
  fi
  java -jar "$raiz/backend/$modulo/target/$modulo.jar" > "$raiz/backend/$modulo/target/$modulo.log" 2>&1 &
  pids+=("$!")
  for _ in $(seq 60); do
    curl -sf -o /dev/null "http://localhost:$porta/actuator/health" && break
    kill -0 "$!" 2>/dev/null || { echo "$modulo não iniciou; veja o log em target/." >&2; exit 1; }
    sleep 1
  done
  echo "$modulo no ar"
done
echo "Pronto: https://localhost:8443/api/core e https://localhost:8444/api/reports"
wait
