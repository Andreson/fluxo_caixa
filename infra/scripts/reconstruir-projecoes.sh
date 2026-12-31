#!/usr/bin/env bash
# Apaga os saldos do MongoDB e os refaz a partir dos eventos do outbox, no PostgreSQL.
# Uso: reconstruir-projecoes.sh --confirmar
#
# O registro continua funcionando. Os relatórios aparecem incompletos até o fim. Se parar no meio, execute de novo.
# Exportações e auditoria não são alteradas.
set -euo pipefail
[ "$*" = --confirmar ] || { echo "Apaga e refaz os saldos do ambiente local. Uso: $0 --confirmar" >&2; exit 2; }
. "$(dirname "$0")/ambiente.sh"
LIMITE=$((15 * 60))

# Sem um evento para cada lançamento, apagar os saldos perderia informação.
sem_evento="$(sql "SELECT count(*) FROM lancamento_caixa l WHERE NOT EXISTS (SELECT 1 FROM outbox_event e
  WHERE e.empresa_id = l.empresa_id AND e.sequencia = l.sequencia AND e.status <> 'FAILED')")"
[ "$sem_evento" = 0 ] || falhar "$sem_evento lançamentos não têm evento no outbox; nada foi alterado"

echo "Ambiente: $ambiente. Parando a consolidação."
trap 'religar consumer-consolidation-data' EXIT
parar consumer-consolidation-data
[ "$(no_ar consumer-consolidation-data)" = 0 ] || falhar "a consolidação não parou; nada foi alterado"

# deleteMany, e não drop: preserva os índices.
mongo 'for (const c of ["saldo_diario_consolidado", "totais_diarios", "extrato_lancamentos", "eventos_processados",
  "controle_consolidacao"]) db[c].deleteMany({})' >/dev/null
total="$(sql "WITH e AS (UPDATE outbox_event SET status = 'PENDING', retry_count = 0, next_attempt_at = now()
  WHERE status = 'PUBLISHED' RETURNING 1) SELECT count(*) FROM e")"
echo "$total eventos na fila de publicação. Refazendo os saldos."

trap - EXIT
religar consumer-consolidation-data
inicio=$SECONDS
until "$infra/scripts/conferir_saldos.py" >/dev/null 2>&1; do
  ((SECONDS - inicio < LIMITE)) || falhar "os saldos ainda diferem após 15 minutos; veja os logs da consolidação"
  sleep 2
done
echo "PRONTO: saldos refeitos em $((SECONDS - inicio)) s, iguais aos lançamentos do PostgreSQL."
