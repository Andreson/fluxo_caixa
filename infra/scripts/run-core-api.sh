#!/usr/bin/env bash
# Executa a core-api na máquina local, contra os serviços do Compose.
set -euo pipefail
raiz="$(cd "$(dirname "$0")/../.." && pwd)"
set -a; . "$raiz/infra/.env"; set +a
export SPRING_PROFILES_ACTIVE=local
export TLS_CERTIFICADO="file:$raiz/infra/certs/servidor.crt"
export TLS_CHAVE="file:$raiz/infra/certs/servidor.key"
export TLS_CA="file:$raiz/infra/certs/ca.crt"
mvn -q -f "$raiz/backend/pom.xml" -pl core-api -am package -DskipTests
exec java -jar "$raiz/backend/core-api/target/core-api.jar"
