#!/usr/bin/env bash
# SC-001 e SC-002: registra sem parar com consolidação e relatórios fora do ar, religa e confere os saldos.
# Uso: teste-isolamento.sh [minutos=10] [registros por segundo=2]. A meta da SC-001 é de 30 minutos: use 30 para comprová-la.
# Exige o sistema no ar no cluster kind (k8s-local.sh) ou no Compose (--profile apps).
set -euo pipefail
minutos="${1:-10}" taxa="${2:-2}"
infra="$(cd "$(dirname "$0")/.." && pwd)"
parados=(reports-api consumer-consolidation-data)
LIMITE=$((15 * 60))
resumo="$(mktemp)"

k() { kubectl --context kind-fluxo-caixa -n fluxo-caixa "$@"; }
dc() { docker compose -f "$infra/docker-compose.yml" --profile apps "$@"; }
if k get deployment core-api >/dev/null 2>&1; then
  ambiente="cluster kind"
  parar() { k scale "${parados[@]/#/deployment/}" --replicas=0 >/dev/null
            k wait --for=delete pod -l "app.kubernetes.io/name in (reports-api,consumer-consolidation-data)" --timeout=90s >/dev/null; }
  religar() { k scale "${parados[@]/#/deployment/}" --replicas=1 >/dev/null; }
  no_ar() { k get pods --no-headers -l "app.kubernetes.io/name in (reports-api,consumer-consolidation-data)" 2>/dev/null | grep -c .; }
else
  ambiente="Compose"
  parar() { dc stop "${parados[@]}" >/dev/null 2>&1; }
  religar() { dc start "${parados[@]}" >/dev/null 2>&1; }
  no_ar() { dc ps --services --status running | grep -cE '^(reports-api|consumer-consolidation-data)$'; }
fi
total() { dc exec -T postgres psql -U postgres -d fluxo_caixa -Atc 'select count(*) from lancamento_caixa'; }
falhar() { echo "FALHOU: $*" >&2; exit 1; }

echo "Ambiente: $ambiente. $minutos min sem leitura, $taxa registro(s) por segundo."
"$infra/scripts/conferir_saldos.py" || falhar "os saldos já estavam diferentes antes do teste"
antes="$(total)"

trap 'religar; rm -f "$resumo"' EXIT
parar
[ "$(no_ar || true)" = 0 ] || falhar "os serviços de leitura não pararam"

# Impede que o Mac durma no meio do teste.
acordado=(); command -v caffeinate >/dev/null && acordado=(caffeinate -i)
"${acordado[@]}" k6 run --quiet --no-usage-report -e MODO=continuo -e TAXA="$taxa" -e DURACAO="${minutos}m" \
  -e RESUMO="$resumo" "$infra/k6/load-test-transactions.js" || falhar "houve registro não confirmado"

[ "$(no_ar || true)" = 0 ] || falhar "a leitura voltou durante o teste"
confirmados="$(python3 -c 'import json,sys; print(json.load(open(sys.argv[1]))["confirmados"]["values"]["count"])' "$resumo")"
gravados=$(($(total) - antes))
[ "$gravados" = "$confirmados" ] || falhar "$confirmados confirmados, mas $gravados gravados"
if "$infra/scripts/conferir_saldos.py"; then falhar "os saldos mudaram com a consolidação parada"; fi

religar
inicio=$SECONDS
until "$infra/scripts/conferir_saldos.py" >/dev/null 2>&1; do
  ((SECONDS - inicio < LIMITE)) || falhar "ainda há diferença 15 minutos após o retorno"
  sleep 1
done
echo "PASSOU: $confirmados de $confirmados confirmados; diferença de R$ 0,00 em $((SECONDS - inicio)) s após o retorno."
