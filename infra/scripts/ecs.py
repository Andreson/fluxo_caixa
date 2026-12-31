#!/usr/bin/env python3
"""Deploy das aplicações no ECS Fargate. Passo a passo em infra/ecs/README.md.

imagens, deploy e preparar-dados só rodam no GitHub Actions (infra/ecs/GITHUB.md).

  ecs.py segredos [--dados] [--renovar-tls] [app ...]
                                              grava senhas e certificados internos no Secrets Manager;
                                              com --dados, gera as senhas dos serviços de infra/ecs/dados
  ecs.py preparar-dados                       cria usuários, permissões e filas nesses serviços
  ecs.py imagens  [--versao COMMIT] [app ...] constrói e envia as imagens ao ECR
  ecs.py deploy   [--versao COMMIT] [app ...] implanta e espera; se a versão falhar, o ECS volta à anterior
  ecs.py remover                              apaga os serviços, antes de um terraform destroy

Sem --versao, vale o commit atual. Sem apps, valem todas.
"""
import argparse
import base64
import getpass
import json
import os
import re
import secrets
import subprocess
import sys
import tempfile
import time
from pathlib import Path

RAIZ = Path(__file__).resolve().parents[2]
ECS = RAIZ / "infra" / "ecs"
# A core-api vem primeiro porque é ela que aplica as migrations usadas pelo relay.
APPS = ["core-api", "producer-outbox-relay", "consumer-consolidation-data", "reports-api", "frontend"]
SEGREDOS_DAS_APPS = {"SEGREDO_CORE_API": "core-api", "SEGREDO_RELAY": "producer-outbox-relay",
                     "SEGREDO_CONSOLIDACAO": "consumer-consolidation-data", "SEGREDO_REPORTS": "reports-api"}
TLS = ("TLS_CERTIFICADO", "TLS_CHAVE")
INTERVALO, LIMITE = 10, 30 * 60


class Falha(Exception):
    pass


def exigir_actions():
    """O GitHub Actions é o único caminho de deploy: tudo sai da main, com registro e aprovação."""
    if os.environ.get("GITHUB_ACTIONS") != "true":
        raise Falha("o deploy é feito só pelo GitHub Actions. Veja infra/ecs/GITHUB.md")


def executar(*comando, entrada=None, **opcoes):
    r = subprocess.run([str(c) for c in comando], input=entrada, capture_output=True, text=True, **opcoes)
    if r.returncode:
        raise Falha(f"{' '.join(str(c) for c in comando[:4])}: {r.stderr.strip()}")
    return r.stdout


def aws(regiao, *argumentos, corpo=None):
    comando = ["aws", *argumentos, "--region", regiao, "--output", "json", "--no-cli-pager"]
    # O corpo pode ter segredos e a linha de comando é visível a outros processos. O arquivo
    # temporário só pode ser lido por este usuário; a AWS CLI não aceita este corpo pela entrada padrão.
    with tempfile.NamedTemporaryFile("w", suffix=".json") as arquivo:
        if corpo is not None:
            json.dump(corpo, arquivo)
            arquivo.flush()
            comando += ["--cli-input-json", f"file://{arquivo.name}"]
        saida = executar(*comando)
    return json.loads(saida) if saida.strip() else {}


def ler_saida(pasta, saida, copia):
    """Saída do Terraform, ou a cópia em arquivo, para máquinas sem o Terraform."""
    arquivo = ECS / copia
    if arquivo.exists():
        return json.loads(arquivo.read_text())
    try:
        return json.loads(executar("terraform", f"-chdir={ECS / pasta}", "output", "-json", saida))
    except FileNotFoundError:
        raise Falha(f"Terraform não encontrado. Instale-o ou gere infra/ecs/{copia} (veja o README).")


def ler_plataforma():
    return ler_saida("terraform", "deploy", "saidas.json")


def ler_dados():
    return ler_saida("dados", "preparo", "saidas-dados.json")


def ler_ambiente(arquivo=ECS / "ambiente.env"):
    if not arquivo.exists():
        raise Falha("copie infra/ecs/ambiente.env.example para ambiente.env e preencha")
    linhas = (linha.strip() for linha in arquivo.read_text().splitlines())
    ambiente = dict(linha.split("=", 1) for linha in linhas if linha and not linha.startswith("#"))
    pendentes = [c for c, v in ambiente.items() if "SUBSTITUIR" in v and not (c == "REDIS_HOST" and sem_cache(ambiente))]
    if pendentes:
        raise Falha(f"preencha em ambiente.env: {', '.join(pendentes)}")
    return ambiente


def sem_cache(ambiente):
    return ambiente.get("CACHE_HABILITADO") == "false"


def dispensados(ambiente):
    """Variáveis e segredos sem uso no modo escolhido; o ECS não inicia a tarefa se um segredo citado faltar."""
    nomes = set()
    if ambiente.get("OUTBOX_TYPE") != "CDC":
        nomes.add("OUTBOX_CDC_DB_PASSWORD")
    if sem_cache(ambiente):
        nomes |= {"REDIS_HOST", "REDIS_PASSWORD", "SPRING_DATA_REDIS_SSL_ENABLED", "SPRING_DATA_REDIS_SSL_BUNDLE"}
    if not ambiente.get("IDP_ADMIN_URL"):  # sem ela, só a gestão de usuários fica indisponível
        nomes |= {"IDP_ADMIN_URL", "IDP_GESTAO_SEGREDO", "IDP_ADMIN_SSL_BUNDLE"}
    if ambiente.get("DADOS_DE_TESTE") != "true":
        nomes.add("SPRING_FLYWAY_LOCATIONS")
    if not ambiente.get("SERVICOS_CA_B64"):  # só infra/ecs/conteineres usa CA própria
        nomes |= {"SPRING_RABBITMQ_SSL_BUNDLE", "SPRING_DATA_REDIS_SSL_BUNDLE", "IDP_ADMIN_SSL_BUNDLE",
                  "SPRING_SSL_BUNDLE_PEM_SERVICOS_TRUSTSTORE_CERTIFICATE"}
    if not ambiente.get("MONGO_CA") and not ambiente.get("SERVICOS_CA_B64"):  # vale a lista de CAs do Java
        nomes |= {"SPRING_MONGODB_SSL_BUNDLE", "SPRING_SSL_BUNDLE_PEM_MONGO_TRUSTSTORE_CERTIFICATE"}
    return nomes


def ler_manifesto(app, tipo):
    return json.loads((ECS / "manifestos" / app / f"{tipo}.json").read_text())


def preencher(objeto, valores):
    """Troca ${NOME} nos textos do manifesto. $NOME, sem chaves, é do shell do contêiner e não muda."""
    if isinstance(objeto, dict):
        return {c: preencher(v, valores) for c, v in objeto.items()}
    if isinstance(objeto, list):
        return [preencher(v, valores) for v in objeto]
    if not isinstance(objeto, str):
        return objeto

    def trocar(achado):
        valor = valores.get(achado[1])
        if not valor:
            raise Falha(f"falta o valor de {achado[1]}")
        return valor
    return re.sub(r"\$\{([A-Z0-9_]+)\}", trocar, objeto)


def valores_da_app(plataforma, ambiente, app, versao):
    comuns = {c: v for c, v in plataforma.items() if c != "apps"}
    da_app = plataforma["apps"][app]
    valores = {**ambiente, **comuns, **da_app, "IMAGEM": f"{da_app['REPOSITORIO']}:{versao}"}
    if ambiente.get("MONGO_CA"):
        arquivo = ECS / "ca" / ambiente["MONGO_CA"]
        if not arquivo.is_file():
            raise Falha(f"MONGO_CA: não há infra/ecs/ca/{ambiente['MONGO_CA']}")
        valores["MONGO_CA_PEM"] = arquivo.read_text()
    elif ambiente.get("SERVICOS_CA_B64"):
        ca = base64.b64decode(ambiente["SERVICOS_CA_B64"]).decode()
        valores |= {"MONGO_CA_PEM": ca, "SERVICOS_CA_PEM": ca}
    return valores


def montar_tarefa(plataforma, ambiente, app, versao):
    tarefa = ler_manifesto(app, "task-definition")
    fora = dispensados(ambiente)
    for conteiner in tarefa["containerDefinitions"]:
        for lista in ("environment", "secrets"):
            if lista in conteiner:
                conteiner[lista] = [i for i in conteiner[lista] if i["name"] not in fora]
    return preencher(tarefa, valores_da_app(plataforma, ambiente, app, versao))


def segredos_da_app(app, ambiente):
    fora = dispensados(ambiente)
    return [s["name"] for c in ler_manifesto(app, "task-definition")["containerDefinitions"]
            for s in c.get("secrets", []) if s["name"] not in fora]


# --- segredos ---

def gerar_certificado(app):
    """Autoassinado: o ALB cifra a conexão até a tarefa, mas não valida o certificado dela."""
    with tempfile.TemporaryDirectory() as pasta:
        chave, certificado = Path(pasta, "chave"), Path(pasta, "certificado")
        executar("openssl", "req", "-x509", "-newkey", "rsa:2048", "-nodes", "-sha256", "-days", "397",
                 "-subj", f"/CN={app}", "-addext", f"subjectAltName=DNS:{app}", "-keyout", chave, "-out", certificado)
        return dict(zip(TLS, (certificado.read_text(), chave.read_text())))


def gerar_segredo(regiao, dados, nome):
    """Senha nova; a do Redis já existe, porque o ElastiCache a recebe na criação."""
    usuarios = {"CONSOLIDATION_MONGO_URI": ("consolidation", 3000, 10000), "REPORTS_MONGO_URI": ("reports", 2000, 5000)}
    if nome == "REDIS_PASSWORD" and dados.get("REDIS_SEGREDO_ARN"):
        return aws(regiao, "secretsmanager", "get-secret-value",
                   "--secret-id", dados["REDIS_SEGREDO_ARN"])["SecretString"]
    if nome in usuarios:
        usuario, conexao, resposta = usuarios[nome]
        # Os usuários do DocumentDB ficam no banco admin, e ele não aceita retryWrites.
        opcoes = dados.get("MONGO_OPCOES", "replicaSet=rs0&retryWrites=false")
        return (f"mongodb://{usuario}:{secrets.token_hex(24)}@{dados['MONGO_HOST']}:27017/fluxo_caixa"
                f"?authSource=admin&tls=true&{opcoes}&serverSelectionTimeoutMS={conexao}"
                f"&connectTimeoutMS={conexao}&socketTimeoutMS={resposta}")
    return secrets.token_hex(24)


def gravar_segredos(plataforma, ambiente, apps, renovar_tls, dados=None):
    regiao = plataforma["REGIAO"]
    for app in apps:
        arn = plataforma["apps"][app]["SEGREDO_ARN"]
        try:
            atual = json.loads(aws(regiao, "secretsmanager", "get-secret-value", "--secret-id", arn)["SecretString"])
        except Falha as e:
            if "ResourceNotFoundException" not in str(e):  # sem permissão ou sem rede não é "vazio"
                raise
            atual = {}
        novo = dict(atual)
        nomes = segredos_da_app(app, ambiente)
        if TLS[0] in nomes and (renovar_tls or not all(atual.get(n) for n in TLS)):
            novo.update(gerar_certificado(app))
        for nome in nomes:
            if nome in TLS:
                continue
            if os.environ.get(nome):
                novo[nome] = os.environ[nome]
            elif not novo.get(nome) and dados:
                novo[nome] = gerar_segredo(regiao, dados, nome)
            elif not novo.get(nome):
                novo[nome] = getpass.getpass(f"{app}: {nome}: ")
                if not novo[nome]:
                    raise Falha(f"{nome} não pode ficar vazio")
        if novo == atual:
            print(f"{app}: sem mudança")
            continue
        aws(regiao, "secretsmanager", "put-secret-value",
            corpo={"SecretId": arn, "SecretString": json.dumps(novo)})
        print(f"{app}: gravado ({', '.join(sorted(c for c in novo if novo[c] != atual.get(c)))})")
    print("As tarefas em execução só leem os novos valores no próximo deploy.")


def valores_dos_roteiros(plataforma):
    """Roteiros e segredos das aplicações, usados também por ecs_conteineres.py."""
    pasta = ECS / "dados" / "preparar"
    return {
        **{nome: plataforma["apps"][app]["SEGREDO_ARN"] for nome, app in SEGREDOS_DAS_APPS.items()},
        "ROTEIRO_POSTGRES": (pasta / "postgres.sh").read_text(), "ROTEIRO_MONGO": (pasta / "mongo.js").read_text(),
        "ROTEIRO_RABBITMQ": (pasta / "rabbitmq.py").read_text(),
        "DEFINICOES_RABBITMQ": json.dumps(json.loads((RAIZ / "infra/rabbitmq/definitions.json").read_text())),
    }


def montar_preparo(plataforma, ambiente, dados):
    como_app = {**plataforma, "apps": {"preparar-dados": {**dados, "REPOSITORIO": ""}}}
    return montar_tarefa(como_app, {**ambiente, **valores_dos_roteiros(plataforma)}, "preparar-dados", "")


def preparar_dados(plataforma, ambiente, dados):
    regiao, cluster = plataforma["REGIAO"], plataforma["CLUSTER"]
    tarefa = aws(regiao, "ecs", "register-task-definition", corpo=montar_preparo(plataforma, ambiente, dados))
    resposta = aws(regiao, "ecs", "run-task", corpo={
        "cluster": cluster, "taskDefinition": tarefa["taskDefinition"]["taskDefinitionArn"], "launchType": "FARGATE",
        "networkConfiguration": {"awsvpcConfiguration": {
            "subnets": [plataforma["SUBNET_A"], plataforma["SUBNET_B"]],
            "securityGroups": [dados["SECURITY_GROUP"]], "assignPublicIp": "DISABLED"}}})
    if not resposta.get("tasks"):
        raise Falha(f"a tarefa não iniciou: {resposta.get('failures')}")
    arn, inicio = resposta["tasks"][0]["taskArn"], time.monotonic()
    print("preparando os dados", flush=True)
    while True:
        achadas = aws(regiao, "ecs", "describe-tasks", "--cluster", cluster, "--tasks", arn)["tasks"]
        if achadas and achadas[0]["lastStatus"] == "STOPPED":
            break
        if time.monotonic() - inicio > LIMITE:
            raise Falha("tempo esgotado à espera do preparo dos dados")
        time.sleep(INTERVALO)
    # Sem exitCode, o contêiner nem chegou a iniciar.
    falhos = [c["name"] for c in achadas[0]["containers"] if c.get("exitCode") != 0]
    if falhos:
        raise Falha(f"preparo não concluído ({', '.join(falhos)}): {achadas[0].get('stoppedReason', '')}\n"
                    f"  Logs: aws logs tail {dados['LOG_GROUP']} --since 30m")
    print("usuários, permissões e filas prontos")


# --- imagens ---

def commit_atual():
    return executar("git", "-C", RAIZ, "rev-parse", "HEAD").strip()


def imagem_existe(plataforma, app, versao):
    repositorio = plataforma["apps"][app]["REPOSITORIO"].split("/", 1)[1]
    try:
        aws(plataforma["REGIAO"], "ecr", "describe-images", "--repository-name", repositorio,
            "--image-ids", f"imageTag={versao}")
        return True
    except Falha as e:
        if "ImageNotFoundException" in str(e):
            return False
        raise


def entrar_no_ecr(regiao, repositorio):
    senha = executar("aws", "ecr", "get-login-password", "--region", regiao)
    executar("docker", "login", "--username", "AWS", "--password-stdin", repositorio.split("/", 1)[0], entrada=senha)


def construir_e_enviar(app, imagem, origem):
    print(f"{app}: construindo e enviando", flush=True)
    for comando in (["build", "--platform", "linux/arm64", "-t", imagem, *origem], ["push", imagem]):
        if subprocess.run(["docker", *map(str, comando)]).returncode:
            raise Falha(f"docker {comando[0]} de {app}")


def enviar_imagens(plataforma, ambiente, apps, versao):
    # A etiqueta é o commit: construir com mudanças locais, ou em outro commit, mentiria sobre o conteúdo.
    if versao != commit_atual() or executar("git", "-C", RAIZ, "status", "--porcelain", "--", "backend", "frontend"):
        raise Falha("a imagem leva o número do commit: faça checkout dele, sem mudanças em backend/ e frontend/")
    entrar_no_ecr(plataforma["REGIAO"], plataforma["apps"][apps[0]]["REPOSITORIO"])
    for app in apps:
        if imagem_existe(plataforma, app, versao):
            print(f"{app}: a versão já está no ECR")
            continue
        imagem = f"{plataforma['apps'][app]['REPOSITORIO']}:{versao}"
        if app == "frontend":
            origem = ["--build-arg", f"VITE_OIDC_AUTHORITY={ambiente['IDP_EMISSOR']}", RAIZ / "frontend"]
        else:
            origem = ["--build-arg", f"MODULO={app}", RAIZ / "backend"]
        construir_e_enviar(app, imagem, origem)


# --- deploy ---

def buscar_servico(plataforma, app):
    achados = aws(plataforma["REGIAO"], "ecs", "describe-services",
                  "--cluster", plataforma["CLUSTER"], "--services", app)["services"]
    return next((s for s in achados if s["status"] != "INACTIVE"), None)


def implantar(plataforma, ambiente, app, versao):
    regiao = plataforma["REGIAO"]
    tarefa = aws(regiao, "ecs", "register-task-definition", corpo=montar_tarefa(plataforma, ambiente, app, versao))
    arn = tarefa["taskDefinition"]["taskDefinitionArn"]
    servico = preencher(ler_manifesto(app, "service"),
                        {**valores_da_app(plataforma, ambiente, app, versao), "TASK_DEFINITION_ARN": arn})
    if buscar_servico(plataforma, app):
        servico["service"] = servico.pop("serviceName")
        del servico["launchType"]     # só vale na criação
        del servico["desiredCount"]   # quem decide é o autoscaling
        aws(regiao, "ecs", "update-service", corpo=servico)
    else:
        aws(regiao, "ecs", "create-service", corpo=servico)
    print(f"{app}: implantando {arn.rsplit('/', 1)[-1]}", flush=True)
    return arn


def esperar(plataforma, implantacoes):
    """A espera da AWS CLI considera sucesso a volta à versão anterior; por isso, confere-se a versão."""
    pendentes, inicio = dict(implantacoes), time.monotonic()
    while pendentes:
        for app, arn in list(pendentes.items()):
            servico = buscar_servico(plataforma, app) or {}
            estados = {d["taskDefinition"]: d.get("rolloutState") for d in servico.get("deployments", [])}
            estado = estados.get(arn)
            recente = time.monotonic() - inicio < 60  # a consulta pode demorar a refletir a mudança
            if estado == "COMPLETED":
                print(f"{app}: no ar", flush=True)
                del pendentes[app]
            elif estado == "FAILED" or (estado is None and not recente):
                eventos = "\n".join(f"  {e['message']}" for e in servico.get("events", [])[:5])
                raise Falha(f"{app}: a versão não ficou saudável e foi recusada pelo ECS.\n{eventos}\n"
                            f"  Logs: aws logs tail {plataforma['apps'][app]['LOG_GROUP']} --since 30m")
        if pendentes and time.monotonic() - inicio > LIMITE:
            raise Falha(f"tempo esgotado à espera de: {', '.join(pendentes)}")
        if pendentes:
            time.sleep(INTERVALO)


def configurar_escala(plataforma, app):
    escala = ler_manifesto(app, "autoscaling")
    alvo = {"ServiceNamespace": "ecs", "ResourceId": f"service/{plataforma['CLUSTER']}/{app}",
            "ScalableDimension": "ecs:service:DesiredCount"}
    aws(plataforma["REGIAO"], "application-autoscaling", "register-scalable-target",
        corpo={**alvo, "MinCapacity": escala["minimo"], "MaxCapacity": escala["maximo"]})
    for politica in escala["politicas"]:
        aws(plataforma["REGIAO"], "application-autoscaling", "put-scaling-policy", corpo={
            **alvo, "PolicyName": f"{app}-{politica['nome']}", "PolicyType": "TargetTrackingScaling",
            "TargetTrackingScalingPolicyConfiguration": {
                "TargetValue": politica["meta"], "ScaleOutCooldown": 60, "ScaleInCooldown": 300,
                "PredefinedMetricSpecification": {"PredefinedMetricType": politica["metrica"]}}})


def deploy(plataforma, ambiente, apps, versao):
    # Antes de mudar algo: se faltar uma imagem ou um valor, a versão atual continua intacta.
    faltam = [app for app in apps if not imagem_existe(plataforma, app, versao)]
    if faltam:
        raise Falha(f"imagem {versao} não encontrada no ECR para: {', '.join(faltam)}. Rode antes: ecs.py imagens")
    for app in apps:
        montar_tarefa(plataforma, ambiente, app, versao)
    for grupo in ([a for a in apps if a == "core-api"], [a for a in apps if a != "core-api"]):
        esperar(plataforma, {app: implantar(plataforma, ambiente, app, versao) for app in grupo})
        for app in grupo:
            configurar_escala(plataforma, app)


def remover(plataforma, apps=APPS):
    if input(f"Digite {plataforma['CLUSTER']} para apagar desse cluster {', '.join(apps)}: ") != plataforma["CLUSTER"]:
        raise Falha("cancelado")
    for app in reversed(apps):
        if buscar_servico(plataforma, app):
            aws(plataforma["REGIAO"], "ecs", "delete-service", "--cluster", plataforma["CLUSTER"],
                "--service", app, "--force")
            print(f"{app}: removido")


def main():
    leitor = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    leitor.add_argument("acao", choices=["segredos", "preparar-dados", "imagens", "deploy", "remover"])
    leitor.add_argument("apps", nargs="*", metavar="app", help=", ".join(APPS))
    leitor.add_argument("--versao", help="commit completo")
    leitor.add_argument("--renovar-tls", action="store_true")
    leitor.add_argument("--dados", action="store_true", help="gera as senhas dos serviços de infra/ecs/dados")
    opcoes = leitor.parse_args()
    if set(opcoes.apps) - set(APPS):
        leitor.error(f"apps válidas: {', '.join(APPS)}")
    apps = [a for a in APPS if a in opcoes.apps or not opcoes.apps]
    try:
        if opcoes.acao in ("imagens", "deploy", "preparar-dados"):
            exigir_actions()
        plataforma = ler_plataforma()
        if opcoes.acao == "remover":
            return remover(plataforma)
        ambiente = ler_ambiente()
        if opcoes.acao == "preparar-dados":
            return preparar_dados(plataforma, ambiente, ler_dados())
        if opcoes.acao == "segredos":
            return gravar_segredos(plataforma, ambiente, apps, opcoes.renovar_tls,
                                   ler_dados() if opcoes.dados else None)
        versao = opcoes.versao or commit_atual()
        if not re.fullmatch(r"[0-9a-f]{40}", versao):
            raise Falha("--versao deve ser o commit completo, com 40 caracteres")
        (enviar_imagens if opcoes.acao == "imagens" else deploy)(plataforma, ambiente, apps, versao)
    except Falha as e:
        sys.exit(f"FALHOU: {e}")


if __name__ == "__main__":
    main()
