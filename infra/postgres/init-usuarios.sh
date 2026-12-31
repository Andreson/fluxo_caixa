#!/bin/bash
# Cria o banco e um usuário por serviço. As permissões por tabela ficam na migration V3.
set -euo pipefail
psql -v ON_ERROR_STOP=1 --username "$POSTGRES_USER" --dbname postgres \
  -v migracao="$CORE_MIGRACAO_PASSWORD" -v core="$CORE_API_DB_PASSWORD" -v relay="$OUTBOX_RELAY_DB_PASSWORD" <<'SQL'
CREATE ROLE core_migracao LOGIN PASSWORD :'migracao';
CREATE ROLE core_api LOGIN PASSWORD :'core';
CREATE ROLE outbox_relay LOGIN PASSWORD :'relay';
CREATE DATABASE fluxo_caixa OWNER core_migracao;
REVOKE ALL ON DATABASE fluxo_caixa FROM PUBLIC;
GRANT CONNECT ON DATABASE fluxo_caixa TO core_api, outbox_relay;
\connect fluxo_caixa
REVOKE ALL ON SCHEMA public FROM PUBLIC;
GRANT USAGE, CREATE ON SCHEMA public TO core_migracao;
GRANT USAGE ON SCHEMA public TO core_api, outbox_relay;
SQL
