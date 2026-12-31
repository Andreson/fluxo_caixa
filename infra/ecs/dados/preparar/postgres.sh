# Usuários e banco, como em infra/postgres, para o administrador do RDS, que não é superusuário.
# Pode ser repetido: também serve para aplicar senhas trocadas. As permissões por tabela ficam na migration V3.
set -euo pipefail
printf '%s\n' "$CA_AWS" > /tmp/ca.pem
export PGSSLROOTCERT=/tmp/ca.pem
psql -q -v ON_ERROR_STOP=1 -d postgres \
  -v migracao="$CORE_MIGRACAO_PASSWORD" -v core="$CORE_API_DB_PASSWORD" -v relay="$OUTBOX_RELAY_DB_PASSWORD" <<'SQL'
SELECT format('CREATE ROLE %I', u) FROM unnest(ARRAY['core_migracao', 'core_api', 'outbox_relay']) u
  WHERE NOT EXISTS (SELECT FROM pg_roles WHERE rolname = u) \gexec
ALTER ROLE core_migracao LOGIN PASSWORD :'migracao';
ALTER ROLE core_api LOGIN PASSWORD :'core';
ALTER ROLE outbox_relay LOGIN PASSWORD :'relay';
-- Desde o PostgreSQL 16, criar um papel não basta para agir em nome dele.
GRANT core_migracao TO CURRENT_USER;
SELECT 'CREATE DATABASE fluxo_caixa OWNER core_migracao'
  WHERE NOT EXISTS (SELECT FROM pg_database WHERE datname = 'fluxo_caixa') \gexec
\connect fluxo_caixa
SET ROLE core_migracao;
REVOKE ALL ON DATABASE fluxo_caixa FROM PUBLIC;
GRANT CONNECT ON DATABASE fluxo_caixa TO core_api, outbox_relay;
REVOKE ALL ON SCHEMA public FROM PUBLIC;
GRANT USAGE, CREATE ON SCHEMA public TO core_migracao;
GRANT USAGE ON SCHEMA public TO core_api, outbox_relay;
SQL
if [ -n "${OUTBOX_CDC_DB_PASSWORD:-}" ]; then
  psql -q -v ON_ERROR_STOP=1 -d fluxo_caixa -v senha="$OUTBOX_CDC_DB_PASSWORD" <<'SQL'
SELECT 'CREATE ROLE outbox_cdc' WHERE NOT EXISTS (SELECT FROM pg_roles WHERE rolname = 'outbox_cdc') \gexec
ALTER ROLE outbox_cdc LOGIN CONNECTION LIMIT 10 PASSWORD :'senha';
-- No RDS, o papel rds_replication substitui o atributo REPLICATION.
SELECT CASE WHEN EXISTS (SELECT FROM pg_roles WHERE rolname = 'rds_replication')
  THEN 'GRANT rds_replication TO outbox_cdc' ELSE 'ALTER ROLE outbox_cdc REPLICATION' END \gexec
SET ROLE core_migracao;
GRANT CONNECT ON DATABASE fluxo_caixa TO outbox_cdc;
SQL
fi
echo "PostgreSQL pronto"
