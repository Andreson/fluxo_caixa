#!/usr/bin/env bash
# NFR-009: valores, descrições, motivos e tokens não podem aparecer nos logs.
# Registra um lançamento com dados únicos, estorna, consulta, exporta e procura esses dados nos logs.
# Deixa dois lançamentos na empresa B, que se anulam.
set -euo pipefail
. "$(dirname "$0")/ambiente.sh"
SERVICOS=(core-api producer-outbox-relay consumer-consolidation-data reports-api frontend)
pasta="$(mktemp -d)"; trap 'rm -rf "$pasta"' EXIT
chmod 700 "$pasta"

python3 - "$infra/certs/ca.crt" "$pasta/procurar" "$pasta/id" <<'PY'
import datetime, json, random, ssl, sys, time, urllib.error, urllib.parse, urllib.request, uuid

contexto = ssl.create_default_context(cafile=sys.argv[1])
BASE = "https://localhost:5173/api"


def chamar(url, corpo=None, cabecalhos=None):
    r = urllib.request.Request(url, data=corpo, headers=cabecalhos or {})
    return json.load(urllib.request.urlopen(r, context=contexto, timeout=30))


login = urllib.parse.urlencode({"grant_type": "password", "client_id": "postman", "username": "gerente.b",
                                "password": "gerente.b-dev"}).encode()
token = chamar("https://localhost:9443/realms/fluxo-caixa/protocol/openid-connect/token", login)["access_token"]
auth = {"Authorization": f"Bearer {token}"}


def gravar(caminho, corpo):
    return chamar(f"{BASE}/{caminho}", json.dumps(corpo).encode(),
                  {**auth, "Content-Type": "application/json", "Idempotency-Key": str(uuid.uuid4())})


hoje = (datetime.datetime.now(datetime.timezone.utc) - datetime.timedelta(hours=3)).date().isoformat()
inteiro, centavos = random.randint(71_000_000, 98_999_999), random.randint(11, 99)
descricao, motivo = f"descricao-{uuid.uuid4().hex}", f"motivo-{uuid.uuid4().hex}"
categoria = next(c["id"] for c in chamar(f"{BASE}/core/v1/categories?active=true", cabecalhos=auth) if c["name"] == "Vendas")
meio = chamar(f"{BASE}/core/v1/payment-methods", cabecalhos=auth)[0]["id"]
lancamento = gravar("core/v1/transactions", {
    "type": "ENTRADA", "amount": f"{inteiro}.{centavos}", "transaction_date": hoje, "category_id": categoria,
    "payment_method_id": meio, "description": descricao})["id"]
gravar(f"core/v1/transactions/{lancamento}/reverse", {"reason": motivo})
# Erro proposital: respostas de erro também não podem levar o conteúdo aos logs.
try:
    gravar("core/v1/transactions", {"type": "X", "amount": f"{inteiro}.{centavos}", "description": descricao})
except urllib.error.HTTPError as e:
    assert e.code in (400, 422), e.code
time.sleep(5)
chamar(f"{BASE}/reports/v1/reports/daily-balance?start_date={hoje}&end_date={hoje}", cabecalhos=auth)
gravar("reports/v1/reports/export", {"start_date": hoje, "end_date": hoje})
time.sleep(5)
with open(sys.argv[2], "w") as f:
    f.write("\n".join([str(inteiro), f"{inteiro:,}", f"{inteiro:,}".replace(",", "."), descricao, motivo,
                       token.split(".")[2]]) + "\n")
with open(sys.argv[3], "w") as f:
    f.write(lancamento)
PY

falhas=0
for servico in "${SERVICOS[@]}"; do registros "$servico" 10m > "$pasta/$servico.log" 2>&1; done
for servico in postgres mongo rabbitmq redis minio keycloak; do
  dc logs --no-log-prefix --since 10m "$servico" > "$pasta/$servico.log" 2>&1
done
[ "$ambiente" = Compose ] || kubectl --context kind-fluxo-caixa -n traefik logs deploy/traefik --since=10m > "$pasta/ingress.log"

# Sem isto, um erro na coleta pareceria sucesso: o id do lançamento é registrado pela consolidação.
grep -qF -f "$pasta/id" "$pasta/consumer-consolidation-data.log" || falhar "os logs não foram coletados"
for arquivo in "$pasta"/*.log; do
  n="$(grep -cF -f "$pasta/procurar" "$arquivo" || true)"
  echo "$(basename "$arquivo" .log): $n ocorrências em $(wc -l < "$arquivo" | tr -d ' ') linhas"
  [ "$n" = 0 ] || falhas=1
done
[ "$falhas" = 0 ] || falhar "há dados financeiros ou tokens nos logs"
echo "PASSOU: nenhum valor, descrição, motivo ou token nos logs."
