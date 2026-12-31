#!/usr/bin/env bash
# SC-001 e SC-002: registra sem parar com consolidação e relatórios fora do ar, religa e confere os saldos.
# Depois, registra por 1 minuto com o provedor de identidade lento e parado (specs/006-gestao-usuarios, U7).
# Uso: teste-isolamento.sh provedor    só a parte do provedor
#      teste-isolamento.sh [minutos=10] [registros por segundo=2]. A meta da SC-001 é de 30 minutos: use 30 para comprová-la.
# Exige o sistema no ar em cluster (k8s-local.sh) ou no Compose (--profile apps).
set -euo pipefail
so_provedor=; [ "${1:-}" != provedor ] || { so_provedor=1; shift; }
minutos="${1:-10}" taxa="${2:-2}"
parados=(reports-api consumer-consolidation-data)
LIMITE=$((15 * 60))
resumo="$(mktemp)"

. "$(dirname "$0")/ambiente.sh"
# Impede que o Mac durma no meio do teste.
acordado=(); command -v caffeinate >/dev/null && acordado=(caffeinate -i)
total() { dc exec -T postgres psql -U postgres -d fluxo_caixa -Atc 'select count(*) from lancamento_caixa'; }

provedor() {
  local registro
  trap 'dc unpause keycloak >/dev/null 2>&1 || true; dc start keycloak >/dev/null 2>&1 || true; rm -f "$resumo" "$resumo.token"' EXIT
  echo "Registrando por 60 s com o Keycloak lento e, depois, parado."
  # Os tokens são obtidos antes da falha e valem por todo o teste.
  "$infra/scripts/gestao_indisponivel.py" preparar "$resumo.token"
  "${acordado[@]}" k6 run --quiet --no-usage-report -e MODO=continuo -e TAXA="$taxa" -e DURACAO=60s \
    -e RESUMO="$resumo" "$infra/k6/load-test-transactions.js" & registro=$!
  sleep 8
  dc pause keycloak >/dev/null 2>&1
  "$infra/scripts/gestao_indisponivel.py" conferir "$resumo.token" || falhar "a gestão não respondeu 503 a tempo com o provedor lento"
  sleep 15
  dc unpause keycloak >/dev/null 2>&1; dc stop keycloak >/dev/null 2>&1
  "$infra/scripts/gestao_indisponivel.py" conferir "$resumo.token" || falhar "a gestão não respondeu 503 a tempo com o provedor parado"
  rm -f "$resumo.token"
  wait "$registro" || falhar "houve registro não confirmado com o provedor fora do ar"
  dc up -d --wait --no-recreate keycloak >/dev/null 2>&1 || falhar "o Keycloak não voltou"
  echo "PASSOU: todos os registros confirmados com o provedor lento e parado; a gestão respondeu 503 em segundos."
}
if [ -n "$so_provedor" ]; then provedor; exit; fi

echo "Ambiente: $ambiente. $minutos min sem leitura, $taxa registro(s) por segundo."
"$infra/scripts/conferir_saldos.py" || falhar "os saldos já estavam diferentes antes do teste"
antes="$(total)"

trap 'religar; rm -f "$resumo"' EXIT
parar "${parados[@]}"
[ "$(no_ar "${parados[@]}" || true)" = 0 ] || falhar "os serviços de leitura não pararam"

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
provedor
