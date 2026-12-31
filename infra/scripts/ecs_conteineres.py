#!/usr/bin/env python3
"""Bancos, RabbitMQ, Redis e Keycloak em contêineres no ECS, só para homologação.
Passo a passo em infra/ecs/conteineres/README.md. imagens e deploy só rodam no GitHub Actions.

  ecs_conteineres.py segredos [--renovar-tls]  gera senhas e certificados no Secrets Manager
  ecs_conteineres.py ambiente                  mostra o conteúdo de infra/ecs/ambiente.env
  ecs_conteineres.py imagens                   constrói e envia a imagem do Keycloak ao ECR
  ecs_conteineres.py deploy [serviço ...]      implanta e espera; se falhar, o ECS volta à versão anterior
  ecs_conteineres.py remover                   apaga os serviços; os dados ficam no EFS

Sem serviços, valem todos.
"""
import argparse
import base64
import json
import secrets
import sys
import tempfile
import time
from pathlib import Path

import ecs
from ecs import Falha, aws, executar

# O Keycloak vem por último porque usa o PostgreSQL.
SERVICOS = ["postgres", "mongo", "rabbitmq", "redis", "keycloak"]
COM_PREPARO = {"postgres", "mongo"}
SENHAS = {
    "postgres": ["POSTGRES_PASSWORD"], "mongo": ["MONGO_INITDB_ROOT_PASSWORD", "CHAVE_REPLICA"],
    "rabbitmq": ["RABBITMQ_ADMIN_PASSWORD"], "redis": [],
    "keycloak": ["KC_DB_PASSWORD", "KC_BOOTSTRAP_ADMIN_PASSWORD", "SENHA_USUARIOS"],
}
CA = "TLS_CA"
KEYCLOAK = ecs.RAIZ / "infra" / "keycloak"
BANCO_DO_KEYCLOAK = r"""
psql -q -v ON_ERROR_STOP=1 -d postgres -v senha="$KC_DB_PASSWORD" <<'SQL'
SELECT 'CREATE ROLE keycloak' WHERE NOT EXISTS (SELECT FROM pg_roles WHERE rolname = 'keycloak') \gexec
ALTER ROLE keycloak LOGIN PASSWORD :'senha';
SELECT 'CREATE DATABASE keycloak OWNER keycloak' WHERE NOT EXISTS (SELECT FROM pg_database WHERE datname = 'keycloak') \gexec
REVOKE ALL ON DATABASE keycloak FROM PUBLIC;
SQL
"""
# "localhost" continua válido quando a tarefa muda de endereço.
REPLICA = """try { rs.status() } catch (e) {
  if (e.codeName !== "NotYetInitialized") throw e;
  rs.initiate({ _id: "rs0", members: [{ _id: 0, host: "localhost:27017" }] });
}
while (!db.hello().isWritablePrimary) sleep(500);"""


def ler_conteineres(plataforma):
    """Mesmo formato da plataforma, com os serviços no lugar das aplicações."""
    return {**plataforma, **ecs.ler_saida("conteineres", "conteineres", "saidas-conteineres.json")}


def endereco(conteineres, servico):
    return f"{servico}.{conteineres['DOMINIO_INTERNO']}"


def emissor(conteineres):
    return f"https://{conteineres['DOMINIO']}/auth/realms/fluxo-caixa"


def administracao(conteineres):
    """Pelo nome interno: o balanceador não publica a API administrativa."""
    return f"https://{endereco(conteineres, 'keycloak')}:8443/auth/admin/realms/fluxo-caixa"


def realm(dominio):
    """O realm local com os endereços daqui, sem o cliente de testes manuais e sem as senhas públicas."""
    dados = json.loads((KEYCLOAK / "realm-fluxo-caixa.json").read_text().replace("https://localhost:5173", f"https://{dominio}"))
    dados["clients"] = [c for c in dados["clients"] if c["clientId"] != "postman"]
    for usuario in dados["users"]:
        for credencial in usuario.get("credentials", []):  # a conta de serviço não tem senha
            credencial["value"] = "__SENHA_USUARIOS__"
    return json.dumps(dados, ensure_ascii=False, separators=(",", ":"))


def valores(plataforma, conteineres, ambiente):
    roteiros = ecs.valores_dos_roteiros(plataforma)
    return {
        **ambiente, **roteiros, "IDP_ADMIN_URL": administracao(conteineres), "MONGO_CA": "", "POSTGRES_HOST": endereco(conteineres, "postgres"),
        "SEGREDO_KEYCLOAK": conteineres["apps"]["keycloak"]["SEGREDO_ARN"],
        "ROTEIRO_POSTGRES": roteiros["ROTEIRO_POSTGRES"] + BANCO_DO_KEYCLOAK,
        "ROTEIRO_REPLICA": REPLICA,
        "REALM_KEYCLOAK": realm(conteineres["DOMINIO"]),
    }


# --- segredos ---

def ler_segredo(regiao, arn):
    try:
        return json.loads(aws(regiao, "secretsmanager", "get-secret-value", "--secret-id", arn)["SecretString"])
    except Falha as e:
        if "ResourceNotFoundException" not in str(e):  # sem permissão ou sem rede não é "vazio"
            raise
        return {}


def gerar_certificados(nomes):
    """Uma CA nova e um certificado por serviço. A chave da CA é descartada: ninguém emite outro com ela."""
    with tempfile.TemporaryDirectory() as pasta:
        p = Path(pasta)
        config = p / "ca.cnf"
        config.write_text("[req]\ndistinguished_name=dn\nx509_extensions=v3\nprompt=no\n[dn]\nCN=Fluxo de Caixa homologacao\n"
                          "[v3]\nbasicConstraints=critical,CA:TRUE\nkeyUsage=critical,keyCertSign,cRLSign\n"
                          "subjectKeyIdentifier=hash\n")
        executar("openssl", "req", "-x509", "-newkey", "rsa:2048", "-nodes", "-sha256", "-days", "397",
                 "-config", config, "-keyout", p / "ca.key", "-out", p / "ca.crt")
        certificados = {}
        for i, (servico, nome) in enumerate(nomes.items(), 1):
            extensoes = p / "ext"
            extensoes.write_text(f"basicConstraints=CA:FALSE\nextendedKeyUsage=serverAuth,clientAuth\n"
                                 f"authorityKeyIdentifier=keyid\nsubjectAltName=DNS:{nome},DNS:localhost\n")
            executar("openssl", "req", "-new", "-newkey", "rsa:2048", "-nodes", "-sha256", "-subj", f"/CN={servico}",
                     "-keyout", p / "chave", "-out", p / "pedido")
            executar("openssl", "x509", "-req", "-in", p / "pedido", "-CA", p / "ca.crt", "-CAkey", p / "ca.key",
                     "-set_serial", i, "-days", "397", "-sha256", "-extfile", extensoes, "-out", p / "certificado")
            certificados[servico] = {"TLS_CERTIFICADO": (p / "certificado").read_text(),
                                     "TLS_CHAVE": (p / "chave").read_text(), CA: (p / "ca.crt").read_text()}
        return certificados


def gravar_segredos(plataforma, conteineres, renovar_tls):
    regiao, mongo = plataforma["REGIAO"], endereco(conteineres, "mongo")
    for app in ("consumer-consolidation-data", "reports-api"):
        for nome, valor in ler_segredo(regiao, plataforma["apps"][app]["SEGREDO_ARN"]).items():
            if nome.endswith("_MONGO_URI") and f"@{mongo}:" not in valor:
                raise Falha(f"{app}: {nome} aponta para outro MongoDB. Apague esse valor para usar os contêineres")
    # "CDC" gera também a senha da replicação, para a troca de modo não exigir outro passo.
    ecs.gravar_segredos(plataforma, {"OUTBOX_TYPE": "CDC", "IDP_ADMIN_URL": administracao(conteineres)}, ecs.APPS, False,
                        {"MONGO_HOST": mongo, "MONGO_OPCOES": "directConnection=true"})
    atuais = {s: ler_segredo(regiao, conteineres["apps"][s]["SEGREDO_ARN"]) for s in SERVICOS}
    novos = {s: {**{n: secrets.token_hex(24) for n in SENHAS[s]}, **atuais[s]} for s in SERVICOS}
    if renovar_tls or len({a.get(CA) for a in atuais.values()}) > 1 or not all(a.get(CA) for a in atuais.values()):
        for servico, certificado in gerar_certificados({s: endereco(conteineres, s) for s in SERVICOS}).items():
            novos[servico].update(certificado)
    for servico in SERVICOS:
        if novos[servico] == atuais[servico]:
            print(f"{servico}: sem mudança")
            continue
        aws(regiao, "secretsmanager", "put-secret-value", corpo={
            "SecretId": conteineres["apps"][servico]["SEGREDO_ARN"], "SecretString": json.dumps(novos[servico])})
        print(f"{servico}: gravado")


def mostrar_ambiente(plataforma, conteineres):
    ca = ler_segredo(plataforma["REGIAO"], conteineres["apps"]["postgres"]["SEGREDO_ARN"]).get(CA)
    if not ca:
        raise Falha("rode antes: ecs_conteineres.py segredos")
    linhas = {f"{s.upper()}_HOST": endereco(conteineres, s) for s in ("postgres", "rabbitmq", "redis")}
    linhas |= {"MONGO_CA": "", "SERVICOS_CA_B64": base64.b64encode(ca.encode()).decode(),
               "IDP_EMISSOR": emissor(conteineres),
               "IDP_JWKS_URI": f"{emissor(conteineres)}/protocol/openid-connect/certs",
               "IDP_ADMIN_URL": administracao(conteineres),
               "OUTBOX_TYPE": "SCHEDULE", "CACHE_HABILITADO": "true",
               "DADOS_DE_TESTE": "true"}
    print("\n".join(f"{c}={v}" for c, v in linhas.items()))


# --- imagem do Keycloak ---

def versao_do_keycloak():
    """O último commit que mudou a imagem; os demais não exigem uma nova."""
    partes = [KEYCLOAK / "Dockerfile", KEYCLOAK / "tema"]
    versao = executar("git", "-C", ecs.RAIZ, "log", "-1", "--format=%H", "--", *partes).strip()
    if not versao or executar("git", "-C", ecs.RAIZ, "status", "--porcelain", "--", *partes):
        raise Falha("a imagem leva o número do commit: faça antes o commit de infra/keycloak")
    return versao


def enviar_imagem(conteineres):
    versao, repositorio = versao_do_keycloak(), conteineres["apps"]["keycloak"]["REPOSITORIO"]
    if ecs.imagem_existe(conteineres, "keycloak", versao):
        print("keycloak: a versão já está no ECR")
        return
    ecs.entrar_no_ecr(conteineres["REGIAO"], repositorio)
    ecs.construir_e_enviar("keycloak", f"{repositorio}:{versao}", [KEYCLOAK])


# --- deploy ---

def conferir_preparo(conteineres, servico):
    """O contêiner "preparar" não derruba a tarefa: sem esta conferência, a falha passaria despercebida."""
    regiao, cluster, inicio = conteineres["REGIAO"], conteineres["CLUSTER"], time.monotonic()
    while True:
        arns = aws(regiao, "ecs", "list-tasks", "--cluster", cluster, "--service-name", servico)["taskArns"]
        tarefas = aws(regiao, "ecs", "describe-tasks", "--cluster", cluster, "--tasks", *arns)["tasks"] if arns else []
        codigos = [c["exitCode"] for t in tarefas for c in t["containers"] if c["name"] == "preparar" and "exitCode" in c]
        if codigos == [0]:
            print(f"{servico}: usuários e permissões prontos")
            return
        if codigos:
            raise Falha(f"{servico}: preparo não concluído\n"
                        f"  Logs: aws logs tail {conteineres['apps'][servico]['LOG_GROUP']} --since 30m")
        if time.monotonic() - inicio > 300:
            raise Falha(f"{servico}: tempo esgotado à espera do preparo")
        time.sleep(ecs.INTERVALO)


def deploy(plataforma, conteineres, ambiente, servicos):
    if not ambiente.get("SERVICOS_CA_B64"):
        raise Falha("ambiente.env não é o dos contêineres. Gere-o com: ecs_conteineres.py ambiente")
    if ecs.sem_cache(ambiente):
        servicos = [s for s in servicos if s != "redis"]
    versao = versao_do_keycloak() if "keycloak" in servicos else ""
    if versao and not ecs.imagem_existe(conteineres, "keycloak", versao):
        raise Falha("imagem do Keycloak não encontrada no ECR. Rode antes: ecs_conteineres.py imagens")
    completo = valores(plataforma, conteineres, ambiente)
    for servico in servicos:  # antes de mudar algo: um valor que falte não deixa nada pela metade
        ecs.montar_tarefa(conteineres, completo, servico, versao)
    for grupo in ([s for s in servicos if s != "keycloak"], [s for s in servicos if s == "keycloak"]):
        ecs.esperar(conteineres, {s: ecs.implantar(conteineres, completo, s, versao) for s in grupo})
        for servico in grupo:
            if servico in COM_PREPARO:
                conferir_preparo(conteineres, servico)


def main():
    leitor = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    leitor.add_argument("acao", choices=["segredos", "ambiente", "imagens", "deploy", "remover"])
    leitor.add_argument("servicos", nargs="*", metavar="serviço", help=", ".join(SERVICOS))
    leitor.add_argument("--renovar-tls", action="store_true")
    opcoes = leitor.parse_args()
    if set(opcoes.servicos) - set(SERVICOS):
        leitor.error(f"serviços válidos: {', '.join(SERVICOS)}")
    if opcoes.servicos and opcoes.acao != "deploy":
        leitor.error("só o deploy aceita a escolha de serviços")
    servicos = [s for s in SERVICOS if s in opcoes.servicos or not opcoes.servicos]
    try:
        if opcoes.acao in ("imagens", "deploy"):
            ecs.exigir_actions()
        plataforma = ecs.ler_plataforma()
        conteineres = ler_conteineres(plataforma)
        if opcoes.acao == "segredos":
            gravar_segredos(plataforma, conteineres, opcoes.renovar_tls)
        elif opcoes.acao == "ambiente":
            mostrar_ambiente(plataforma, conteineres)
        elif opcoes.acao == "imagens":
            enviar_imagem(conteineres)
        elif opcoes.acao == "deploy":
            deploy(plataforma, conteineres, ecs.ler_ambiente(), servicos)
        else:
            ecs.remover(conteineres, SERVICOS)
    except Falha as e:
        sys.exit(f"FALHOU: {e}")


if __name__ == "__main__":
    main()
