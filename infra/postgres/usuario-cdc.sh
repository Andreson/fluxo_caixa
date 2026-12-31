#!/bin/bash
# Usuário da replicação lógica (OUTBOX_TYPE=CDC), sem acesso às tabelas. Pode ser repetido.
# O limite é uma conexão por instância: até 5, em dobro durante uma atualização gradual.
set -euo pipefail
psql -v ON_ERROR_STOP=1 --username "$POSTGRES_USER" --dbname fluxo_caixa \
  -v senha="${OUTBOX_CDC_DB_PASSWORD:?defina OUTBOX_CDC_DB_PASSWORD}" <<'SQL'
SELECT 'CREATE ROLE outbox_cdc' WHERE NOT EXISTS (SELECT FROM pg_roles WHERE rolname = 'outbox_cdc') \gexec
ALTER ROLE outbox_cdc LOGIN REPLICATION CONNECTION LIMIT 10 PASSWORD :'senha';
GRANT CONNECT ON DATABASE fluxo_caixa TO outbox_cdc;
SQL
