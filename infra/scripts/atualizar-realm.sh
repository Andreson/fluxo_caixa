#!/usr/bin/env bash
# Leva a um Keycloak já em uso as mudanças de realm-fluxo-caixa.json para a gestão de usuários: política de
# senha, prazo do token, grupos, cliente de gestão e fim da sessão offline. O realm só é importado em volume novo.
# Mantém usuários e senhas, coloca quem tem o papel direto no grupo de mesmo nome e pode ser repetido.
# Uso: atualizar-realm.sh   (KEYCLOAK_URL muda o endereço; padrão: https://localhost:9443)
set -euo pipefail
infra="$(cd "$(dirname "$0")/.." && pwd)"
set -a; . "$infra/.env"; set +a
: "${IDP_GESTAO_SEGREDO:?execute infra/scripts/preparar-ambiente.sh}"

python3 - "$infra/keycloak/realm-fluxo-caixa.json" "$infra/certs/ca.crt" <<'PY'
import json, os, ssl, sys, urllib.error, urllib.parse, urllib.request

BASE = os.environ.get("KEYCLOAK_URL", "https://localhost:9443")
desejado = json.load(open(sys.argv[1]))
contexto = ssl.create_default_context(cafile=sys.argv[2])
REALM = f"/admin/realms/{desejado['realm']}"
GESTAO = "fluxo-caixa-gestao"


def pedir(metodo, caminho, corpo=None, formulario=None):
    # Um token por chamada: o do admin vale só 1 minuto.
    cabecalhos = {}
    if formulario is not None:
        dados = urllib.parse.urlencode(formulario).encode()
    else:
        cabecalhos = {"Authorization": f"Bearer {token()}", "Content-Type": "application/json"}
        dados = None if corpo is None else json.dumps(corpo).encode()
    r = urllib.request.Request(BASE + caminho, data=dados, headers=cabecalhos, method=metodo)
    try:
        with urllib.request.urlopen(r, context=contexto, timeout=30) as resposta:
            texto = resposta.read()
    except urllib.error.HTTPError as e:
        sys.exit(f"FALHOU: {metodo} {caminho.split('?')[0]} respondeu {e.code}")
    except urllib.error.URLError as e:
        sys.exit(f"FALHOU: o Keycloak não respondeu em {BASE} ({e.reason})")
    return json.loads(texto) if texto else None


def token():
    return pedir("POST", "/realms/master/protocol/openid-connect/token", formulario={
        "grant_type": "password", "client_id": "admin-cli", "username": "admin",
        "password": os.environ["KEYCLOAK_ADMIN_PASSWORD"]})["access_token"]


def cliente(nome):
    achados = pedir("GET", f"{REALM}/clients?clientId={nome}")
    return achados[0] if achados else None


pedir("PUT", REALM, {c: desejado[c] for c in ("passwordPolicy", "accessTokenLifespan")})
print("Política de senha e prazo do token: aplicados")

# O Gerente vem primeiro: quem tiver os dois papéis fica só com o maior.
grupos = {}
for nome in ("GERENTE", "OPERADOR"):
    existentes = {g["name"]: g["id"] for g in pedir("GET", f"{REALM}/groups")}
    if nome not in existentes:
        pedir("POST", f"{REALM}/groups", {"name": nome})
        existentes = {g["name"]: g["id"] for g in pedir("GET", f"{REALM}/groups")}
    grupos[nome] = existentes[nome]
    papel = pedir("GET", f"{REALM}/roles/{nome}")
    pedir("POST", f"{REALM}/groups/{grupos[nome]}/role-mappings/realm", [papel])

    movidos = 0
    while usuarios := pedir("GET", f"{REALM}/roles/{nome}/users?max=100"):
        for u in usuarios:
            atuais = {g["name"] for g in pedir("GET", f"{REALM}/users/{u['id']}/groups")}
            # Primeiro o grupo, depois o papel: se parar no meio, ninguém fica sem acesso.
            if not atuais & set(grupos):
                pedir("PUT", f"{REALM}/users/{u['id']}/groups/{grupos[nome]}")
            pedir("DELETE", f"{REALM}/users/{u['id']}/role-mappings/realm", [papel])
            movidos += 1
    print(f"Grupo {nome}: pronto, {movidos} usuário(s) movido(s)")

modelo = next(c for c in desejado["clients"] if c["clientId"] == GESTAO)
modelo = {**modelo, "secret": os.environ["IDP_GESTAO_SEGREDO"]}
atual = cliente(GESTAO)
if atual:
    pedir("PUT", f"{REALM}/clients/{atual['id']}", {**atual, **modelo})
else:
    pedir("POST", f"{REALM}/clients", modelo)
    atual = cliente(GESTAO)
escopos = {e["name"]: e["id"] for e in pedir("GET", f"{REALM}/client-scopes")}
for nome in modelo["defaultClientScopes"]:
    pedir("PUT", f"{REALM}/clients/{atual['id']}/default-client-scopes/{escopos[nome]}")
servico = pedir("GET", f"{REALM}/clients/{atual['id']}/service-account-user")
administracao = cliente("realm-management")["id"]
conta = next(u for u in desejado["users"] if u.get("serviceAccountClientId") == GESTAO)
papeis = [pedir("GET", f"{REALM}/clients/{administracao}/roles/{p}") for p in conta["clientRoles"]["realm-management"]]
pedir("POST", f"{REALM}/users/{servico['id']}/role-mappings/clients/{administracao}", papeis)
print("Cliente de gestão: pronto")

for c in desejado["clients"]:
    existente = cliente(c["clientId"]) if c["clientId"] != GESTAO else None
    if existente and "offline_access" in existente.get("optionalClientScopes", []):
        pedir("DELETE", f"{REALM}/clients/{existente['id']}/optional-client-scopes/{escopos['offline_access']}")
print("Sessão offline: retirada")
print("Pronto. Usuários e senhas foram mantidos.")
PY
