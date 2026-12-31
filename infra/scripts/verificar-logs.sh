#!/usr/bin/env bash
# NFR-009 e gestão de usuários: valores, descrições, motivos, tokens, links, senhas, nomes e e-mails não podem aparecer nos logs.
# Registra um lançamento com dados únicos, estorna, consulta, exporta e procura esses dados nos logs.
# Deixa na empresa B dois lançamentos, que se anulam, e um usuário desabilitado.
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
# Cadastro, repetição recusada e nova senha.
marca = uuid.uuid4().hex[:20]
pessoa = {"name": f"Nome{marca}", "username": f"log.{marca}", "email": f"email{marca}@exemplo.com", "role": "OPERADOR"}
criado = gravar("core/v1/users", pessoa)
try:
    gravar("core/v1/users", pessoa)
except urllib.error.HTTPError as e:
    assert e.code == 409, e.code
usuario = f"core/v1/users/{criado['user']['id']}"
nova = gravar(f"{usuario}/temporary-password", {})
gravar(f"{usuario}/disable", {})
time.sleep(5)
chamar(f"{BASE}/reports/v1/reports/daily-balance?start_date={hoje}&end_date={hoje}", cabecalhos=auth)
gravar("reports/v1/reports/export", {"start_date": hoje, "end_date": hoje})
pdf = f"reports/v1/reports/export/{gravar('reports/v1/reports/export', {'start_date': hoje, 'end_date': hoje, 'format': 'PDF'})['job_id']}"
for _ in range(30):
    time.sleep(1)
    if chamar(f"{BASE}/{pdf}", cabecalhos=auth)["status"] not in ("PENDENTE", "PROCESSANDO"):
        break
link = gravar(f"{pdf}/download-link", {})["url"]
with urllib.request.urlopen(link, context=contexto, timeout=30) as r:
    assert r.read(5) == b"%PDF-"
# Gravar pelo link é recusado, e a recusa também não pode levar o endereço assinado aos logs.
try:
    urllib.request.urlopen(urllib.request.Request(link, data=b"x", method="PUT"), context=contexto, timeout=30)
    raise SystemExit("o link aceitou gravação")
except urllib.error.HTTPError as e:
    assert e.code == 403, e.code
assinatura = urllib.parse.parse_qs(urllib.parse.urlsplit(link).query)["X-Amz-Signature"][0]
time.sleep(5)
with open(sys.argv[2], "w") as f:
    f.write("\n".join([str(inteiro), f"{inteiro:,}", f"{inteiro:,}".replace(",", "."), descricao, motivo, pessoa["name"],
                       pessoa["email"], criado["temporary_password"], nova["temporary_password"],
                       token.split(".")[2], assinatura]) + "\n")
with open(sys.argv[3], "w") as f:
    f.write(lancamento)
PY

falhas=0
for servico in "${SERVICOS[@]}"; do registros "$servico" 10m > "$pasta/$servico.log" 2>&1; done
for servico in postgres mongo rabbitmq redis minio keycloak; do
  dc logs --no-log-prefix --since 10m "$servico" > "$pasta/$servico.log" 2>&1
done
[ "$ambiente" = Compose ] || kubectl --context "$contexto" -n traefik logs deploy/traefik --since=10m > "$pasta/ingress.log"

# Sem isto, um erro na coleta pareceria sucesso: o id do lançamento é registrado pela consolidação.
grep -qF -f "$pasta/id" "$pasta/consumer-consolidation-data.log" || falhar "os logs não foram coletados"
for arquivo in "$pasta"/*.log; do
  n="$(grep -cF -f "$pasta/procurar" "$arquivo" || true)"
  echo "$(basename "$arquivo" .log): $n ocorrências em $(wc -l < "$arquivo" | tr -d ' ') linhas"
  [ "$n" = 0 ] || falhas=1
done
[ "$falhas" = 0 ] || falhar "há dados financeiros, dados pessoais, senhas tokens ou links nos logs"
echo "PASSOU: nenhum valor, descrição, motivo, token, link, senha, nome ou e-mail nos logs."
