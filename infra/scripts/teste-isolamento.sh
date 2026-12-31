#!/usr/bin/env bash
# SC-001 e SC-002: registra sem parar com consolidação e relatórios fora do ar, religa e confere os saldos.
# Uso: teste-isolamento.sh [minutos=10] [registros por segundo=2]. A meta da SC-001 é de 30 minutos: use 30 para comprová-la.
# Exige o sistema no ar em cluster (k8s-local.sh) ou no Compose (--profile apps).
set -euo pipefail
minutos="${1:-10}" taxa="${2:-2}"
parados=(reports-api consumer-consolidation-data)
LIMITE=$((15 * 60))
resumo="$(mktemp)"

. "$(dirname "$0")/ambiente.sh"
total() { dc exec -T postgres psql -U postgres -d fluxo_caixa -Atc 'select count(*) from lancamento_caixa'; }

echo "Ambiente: $ambiente. $minutos min sem leitura, $taxa registro(s) por segundo."
"$infra/scripts/conferir_saldos.py" || falhar "os saldos já estavam diferentes antes do teste"
antes="$(total)"

trap 'religar; rm -f "$resumo"' EXIT
parar "${parados[@]}"
[ "$(no_ar "${parados[@]}" || true)" = 0 ] || falhar "os serviços de leitura não pararam"

# Impede que o Mac durma no meio do teste.
acordado=(); command -v caffeinate >/dev/null && acordado=(caffeinate -i)
"${acordado[@]}" k6 run --quiet --no-usage-report -e MODO=continuo -e TAXA="$taxa" -e DURACAO="${minutos}m" \
  -e RESUMO="$resumo" "$infra/k6/load-test-transactions.js" || falhar "houve registro não confirmado"

[ "$(no_ar "${parados[@]}" || true)" = 0 ] || falhar "a leitura voltou durante o teste"
confirmados="$(python3 -c 'import json,sys; print(json.load(open(sys.argv[1]))["confirmados"]["values"]["count"])' "$resumo")"
gravados=$(($(total) - antes))
[ "$gravados" = "$confirmados" ] || falhar "$confirmados confirmados, mas $gravados gravados"
if "$infra/scripts/conferir_saldos.py"; then falhar "os saldos mudaram com a consolidação parada"; fi

religar "${parados[@]}"
inicio=$SECONDS
until "$infra/scripts/conferir_saldos.py" >/dev/null 2>&1; do
  ((SECONDS - inicio < LIMITE)) || falhar "ainda há diferença 15 minutos após o retorno"
  sleep 1
done
echo "PASSOU: $confirmados de $confirmados confirmados; diferença de R$ 0,00 em $((SECONDS - inicio)) s após o retorno."
