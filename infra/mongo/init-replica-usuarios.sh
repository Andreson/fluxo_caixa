#!/bin/bash
# Sem argumento (docker-entrypoint-initdb.d): cria papéis e um usuário por serviço.
# Com "replica" (healthcheck): inicia o replica set, se preciso, e exige um primário.
set -euo pipefail

if [[ "${1:-}" == "replica" ]]; then
  mongosh --quiet -u "$MONGO_INITDB_ROOT_USERNAME" -p "$MONGO_INITDB_ROOT_PASSWORD" --eval '
    try { rs.status() } catch (e) {
      if (e.codeName !== "NotYetInitialized") throw e;
      rs.initiate({ _id: "rs0", members: [{ _id: 0, host: "mongo:27017" }] });
    }
    quit(db.hello().isWritablePrimary ? 0 : 1);'
  exit $?
fi

mongosh --quiet -u "$MONGO_INITDB_ROOT_USERNAME" -p "$MONGO_INITDB_ROOT_PASSWORD" --eval '
  const banco = "fluxo_caixa";
  const alvo = db.getSiblingDB(banco);
  const projecoes = ["controle_consolidacao", "saldo_diario_consolidado", "totais_diarios",
    "extrato_lancamentos", "eventos_processados"];
  const proprias = ["jobs_exportacao", "auditoria_leitura"];
  const em = (colecoes, actions) => colecoes.map(collection => ({ resource: { db: banco, collection }, actions }));
  const escrita = ["find", "insert", "update", "createCollection", "createIndex", "listIndexes"];
  alvo.createRole({ role: "consolidacao", roles: [], privileges: em(projecoes, escrita) });
  alvo.createRole({ role: "relatorios", roles: [],
    privileges: [...em(projecoes, ["find"]), ...em(proprias, escrita)] });
  alvo.createUser({ user: "consolidation", pwd: process.env.CONSOLIDATION_MONGO_PASSWORD, roles: ["consolidacao"] });
  alvo.createUser({ user: "reports", pwd: process.env.REPORTS_MONGO_PASSWORD, roles: ["relatorios"] });'
