#!/usr/bin/env python3
"""Testa os manifestos e o deploy do ECS sem acessar a AWS: python3 infra/scripts/test_ecs.py"""
import contextlib
import io
import json
import re
import shlex
import unittest
from pathlib import Path
from unittest import mock

import ecs

VERSAO = "a" * 40
AMBIENTE = {"POSTGRES_HOST": "pg", "RABBITMQ_HOST": "mq", "REDIS_HOST": "redis", "IDP_EMISSOR": "https://idp",
            "IDP_JWKS_URI": "https://idp/certs", "OUTBOX_TYPE": "CDC", "CACHE_HABILITADO": "true",
            "MONGO_CA": "rds-us-east-2.pem"}
DADOS = {"EXECUTION_ROLE_ARN": "arn:exec/preparo", "RABBITMQ_URL": "https://mq", "ADMIN_POSTGRES_ARN": "arn:adm/pg",
         "ADMIN_DOCUMENTDB_ARN": "arn:adm/docdb", "ADMIN_RABBITMQ_ARN": "arn:adm/mq",
         "SECURITY_GROUP": "sg-preparo", "LOG_GROUP": "/ecs/preparo",
         "MONGO_HOST": "docdb", "REDIS_SEGREDO_ARN": "arn:redis"}
EXPOSTAS = {"core-api": 8443, "reports-api": 8444, "frontend": 8443}
PLATAFORMA = {
    "REGIAO": "us-east-2", "CLUSTER": "fluxo-caixa", "PREFIXO": "fluxo-caixa", "SUBNET_A": "subnet-a",
    "SUBNET_B": "subnet-b", "S3_BUCKET": "bucket",
    "apps": {a: {"REPOSITORIO": f"1.dkr.ecr/fluxo-caixa/{a}", "EXECUTION_ROLE_ARN": f"arn:exec/{a}",
                 "TASK_ROLE_ARN": "arn:task" if a == "reports-api" else None, "SEGREDO_ARN": f"arn:segredo/{a}",
                 "LOG_GROUP": f"/ecs/{a}", "SECURITY_GROUP": f"sg-{a}",
                 "TARGET_GROUP_ARN": f"arn:tg/{a}" if a in EXPOSTAS else None} for a in ecs.APPS}}


def conteiner(tarefa, nome="app"):
    return next(c for c in tarefa["containerDefinitions"] if c["name"] == nome)


class ManifestosTest(unittest.TestCase):
    def setUp(self):
        self.tarefas = {a: ecs.montar_tarefa(PLATAFORMA, AMBIENTE, a, VERSAO) for a in ecs.APPS}

    def test_todos_os_valores_sao_preenchidos(self):
        for app, tarefa in self.tarefas.items():
            self.assertNotIn("${", json.dumps(tarefa), app)

    def test_so_frontend_e_apis_sao_expostos(self):
        portas = {a: s["loadBalancers"][0]["containerPort"] for a in ecs.APPS
                  if "loadBalancers" in (s := ecs.ler_manifesto(a, "service"))}
        self.assertEqual(portas, EXPOSTAS)
        for app in ecs.APPS:
            rede = ecs.ler_manifesto(app, "service")["networkConfiguration"]["awsvpcConfiguration"]
            self.assertEqual(rede["assignPublicIp"], "DISABLED")

    def test_tarefas_restritas_com_sonda(self):
        for app, tarefa in self.tarefas.items():
            with self.subTest(app):
                principal = conteiner(tarefa)
                self.assertTrue(principal["readonlyRootFilesystem"])
                self.assertEqual(principal["linuxParameters"]["capabilities"], {"drop": ["ALL"]})
                self.assertNotIn("user", principal)  # vale o usuário sem root da imagem
                self.assertIn("healthCheck", principal)
                self.assertEqual(tarefa["runtimePlatform"]["cpuArchitecture"], "ARM64")

    def test_nenhum_segredo_em_variavel_comum(self):
        for app, tarefa in self.tarefas.items():
            for c in tarefa["containerDefinitions"]:
                nomes = [v["name"] for v in c.get("environment", [])]
                self.assertFalse([n for n in nomes if re.search("PASSWORD|SENHA|MONGO_URI|CHAVE", n)], app)
                for s in c.get("secrets", []):
                    self.assertTrue(s["valueFrom"].startswith(f"arn:segredo/{app}:{s['name']}"))

    def test_mesmos_limites_de_escala_do_kubernetes(self):
        for app in ecs.APPS:
            hpa = (ecs.RAIZ / "infra/k8s/base" / f"{app}.yaml").read_text()
            escala = ecs.ler_manifesto(app, "autoscaling")
            self.assertEqual((str(escala["minimo"]), str(escala["maximo"])),
                             (re.search(r"minReplicas: (\d+)", hpa)[1], re.search(r"maxReplicas: (\d+)", hpa)[1]), app)

    def test_variaveis_obrigatorias_das_aplicacoes_sao_entregues(self):
        for app in ecs.APPS[:-1]:
            config = (ecs.RAIZ / "backend" / app / "src/main/resources/application.yml").read_text()
            obrigatorias = set(re.findall(r"\$\{([A-Z0-9_]+)\}", config))
            principal = conteiner(self.tarefas[app])
            entregues = {v["name"] for v in principal["environment"] + principal["secrets"]}
            self.assertEqual(obrigatorias - entregues, set(), app)

    def test_modos_que_dispensam_segredos(self):
        ambiente = {**AMBIENTE, "OUTBOX_TYPE": "SCHEDULE", "CACHE_HABILITADO": "false", "REDIS_HOST": ""}
        self.assertNotIn("OUTBOX_CDC", json.dumps(ecs.montar_tarefa(PLATAFORMA, ambiente, "producer-outbox-relay", VERSAO)))
        self.assertNotIn("REDIS", json.dumps(ecs.montar_tarefa(PLATAFORMA, ambiente, "reports-api", VERSAO)))

    def test_rastreamento_so_quando_pedido(self):
        for app in ecs.APPS[:-1]:
            self.assertNotIn("OTEL", json.dumps(self.tarefas[app]), app)
            ligado = ecs.montar_tarefa(PLATAFORMA, {**AMBIENTE, "RASTREAMENTO_HABILITADO": "true"}, app, VERSAO)
            self.assertIn({"name": "OTEL_TRACING_ENABLED", "value": "true"}, conteiner(ligado)["environment"], app)

    def test_dados_de_teste_so_quando_pedidos(self):
        self.assertNotIn("db/dev", json.dumps(self.tarefas["core-api"]))
        tarefa = ecs.montar_tarefa(PLATAFORMA, {**AMBIENTE, "DADOS_DE_TESTE": "true"}, "core-api", VERSAO)
        self.assertIn("db/dev", json.dumps(tarefa))

    def test_gestao_de_usuarios_so_com_o_endereco_administrativo(self):
        self.assertNotIn("IDP_ADMIN", json.dumps(self.tarefas["core-api"]))
        self.assertNotIn("IDP_GESTAO", json.dumps(self.tarefas["core-api"]))
        tarefa = conteiner(ecs.montar_tarefa(PLATAFORMA, {**AMBIENTE, "IDP_ADMIN_URL": "https://idp/admin"}, "core-api", VERSAO))
        self.assertIn({"name": "IDP_ADMIN_URL", "value": "https://idp/admin"}, tarefa["environment"])
        self.assertIn("IDP_GESTAO_SEGREDO", [s["name"] for s in tarefa["secrets"]])
        self.assertNotIn("SSL_BUNDLE", json.dumps(tarefa))

    def test_ca_do_documentdb_so_quando_informada(self):
        for app in ("reports-api", "consumer-consolidation-data"):
            self.assertIn("BEGIN CERTIFICATE", json.dumps(self.tarefas[app]))
            sem_ca = ecs.montar_tarefa(PLATAFORMA, {**AMBIENTE, "MONGO_CA": ""}, app, VERSAO)
            self.assertNotIn("SSL_BUNDLE", json.dumps(sem_ca))
        with self.assertRaisesRegex(ecs.Falha, "MONGO_CA"):
            ecs.montar_tarefa(PLATAFORMA, {**AMBIENTE, "MONGO_CA": "outra.pem"}, "reports-api", VERSAO)

    def test_mesmos_papeis_do_mongodb_local(self):
        def papeis(arquivo):
            texto = (ecs.RAIZ / "infra" / arquivo).read_text()
            return [re.sub(r"\s+", " ", re.search(rf"const {n} = (\[.*?\]);", texto, re.S)[1])
                    for n in ("projecoes", "proprias", "escrita")]
        self.assertEqual(papeis("ecs/dados/preparar/mongo.js"), papeis("mongo/init-replica-usuarios.sh"))

    def test_valor_ausente_interrompe(self):
        with self.assertRaisesRegex(ecs.Falha, "POSTGRES_HOST"):
            ecs.montar_tarefa(PLATAFORMA, {**AMBIENTE, "POSTGRES_HOST": ""}, "core-api", VERSAO)


class AwsSimulada:
    saidas_preparo = (0, 0, 0)

    def __init__(self, existentes=(), recusar=(), sem_imagem=()):
        self.existentes, self.recusar, self.sem_imagem = set(existentes), set(recusar), sem_imagem
        self.chamadas, self.segredos = [], {}

    def __call__(self, regiao, servico, acao, *argumentos, corpo=None):
        self.chamadas.append((acao, corpo or argumentos))
        if acao == "describe-images":
            if any(argumentos[1].endswith(a) for a in self.sem_imagem):
                raise ecs.Falha("ImageNotFoundException")
        elif acao == "register-task-definition":
            return {"taskDefinition": {"taskDefinitionArn": f"arn:td/{corpo['family']}:2"}}
        elif acao == "create-service":
            self.existentes.add(corpo["serviceName"])
        elif acao == "describe-services":
            app = argumentos[-1]
            if app not in self.existentes:
                return {"services": []}
            estado = "FAILED" if app in self.recusar else "COMPLETED"
            return {"services": [{"status": "ACTIVE", "events": [{"message": "tarefa parou"}], "deployments": [
                {"taskDefinition": f"arn:td/fluxo-caixa-{app}:2", "rolloutState": estado}]}]}
        elif acao == "run-task":
            return {"tasks": [{"taskArn": "arn:tarefa"}]}
        elif acao == "describe-tasks":
            return {"tasks": [{"lastStatus": "STOPPED", "containers": [
                {"name": n, "exitCode": c} for n, c in zip(("postgres", "documentdb", "rabbitmq"), self.saidas_preparo)]}]}
        elif acao == "get-secret-value":
            if argumentos[1] not in self.segredos:
                raise ecs.Falha("ResourceNotFoundException")
            return {"SecretString": self.segredos[argumentos[1]]}
        elif acao == "put-secret-value":
            self.segredos[corpo["SecretId"]] = corpo["SecretString"]
        return {}

    def acoes(self, nome):
        return [c for a, c in self.chamadas if a == nome]


class DeployTest(unittest.TestCase):
    def rodar(self, simulada, funcao, *argumentos):
        saida = io.StringIO()
        with mock.patch.object(ecs, "aws", simulada), contextlib.redirect_stdout(saida):
            funcao(PLATAFORMA, *argumentos)
        return saida.getvalue()

    def test_primeiro_deploy_cria_so_a_aplicacao_pedida(self):
        for app in ecs.APPS:
            simulada = AwsSimulada()
            self.rodar(simulada, ecs.deploy, AMBIENTE, app, VERSAO)
            self.assertEqual([s["serviceName"] for s in simulada.acoes("create-service")], [app])
            self.assertEqual(len(simulada.acoes("register-scalable-target")), 1)

    def test_atualizacao_nao_mexe_na_quantidade_de_tarefas(self):
        simulada = AwsSimulada(existentes=ecs.APPS)
        self.rodar(simulada, ecs.deploy, AMBIENTE, "core-api", VERSAO)
        (servico,) = simulada.acoes("update-service")
        self.assertNotIn("desiredCount", servico)
        self.assertEqual(servico["service"], "core-api")

    def test_versao_recusada_falha_e_nao_muda_a_escala(self):
        simulada = AwsSimulada(existentes=ecs.APPS, recusar=["core-api"])
        with self.assertRaisesRegex(ecs.Falha, "tarefa parou"):
            self.rodar(simulada, ecs.deploy, AMBIENTE, "core-api", VERSAO)
        self.assertEqual(simulada.acoes("register-scalable-target"), [])

    def test_sem_imagem_nada_muda(self):
        simulada = AwsSimulada(existentes=ecs.APPS, sem_imagem=["frontend"])
        with self.assertRaisesRegex(ecs.Falha, "frontend"):
            self.rodar(simulada, ecs.deploy, AMBIENTE, "frontend", VERSAO)
        self.assertEqual({a for a, _ in simulada.chamadas}, {"describe-images"})

    def test_comandos_do_workflow_sao_aceitos_em_qualquer_ordem(self):
        base = (ecs.RAIZ / ".github/workflows/_ecs-app.yml").read_text()
        comandos = re.findall(r"scripts/ecs\.py (.+)$", base, re.M)
        self.assertEqual(len(comandos), 2)
        for comando in [*comandos, 'deploy --versao "$COMMIT" "$APP"']:
            argumentos = shlex.split(comando.replace("$COMMIT", VERSAO).replace("$APP", "core-api"))
            with self.subTest(comando), mock.patch.dict("os.environ", {"GITHUB_ACTIONS": "true"}), \
                    mock.patch("sys.argv", ["ecs.py", *argumentos]), mock.patch.object(ecs, "ler_plataforma"), \
                    mock.patch.object(ecs, "ler_ambiente"), mock.patch.object(ecs, "enviar_imagem") as imagem, \
                    mock.patch.object(ecs, "deploy") as deploy:
                ecs.main()
                chamada = imagem if argumentos[0] == "imagens" else deploy
                self.assertEqual(chamada.call_args.args[2:], ("core-api", VERSAO))

    def test_deploy_de_um_so_conteiner_por_vez(self):
        for argumentos in (["deploy"], ["deploy", "core-api", "reports-api"], ["imagens"], ["imagens", *ecs.APPS]):
            simulada = AwsSimulada()
            with mock.patch.dict("os.environ", {"GITHUB_ACTIONS": "true"}), mock.patch("sys.argv", ["ecs.py", *argumentos]), \
                    mock.patch.object(ecs, "aws", simulada), contextlib.redirect_stderr(io.StringIO()) as erro, \
                    self.assertRaises(SystemExit):
                ecs.main()
            self.assertIn("uma só aplicação", erro.getvalue())
            self.assertEqual(simulada.chamadas, [])

    def test_segredos_sao_completados_sem_trocar_os_existentes(self):
        simulada = AwsSimulada()
        with mock.patch.dict("os.environ", {"CORE_API_DB_PASSWORD": "s1", "CORE_MIGRACAO_PASSWORD": "s2"}):
            saida = self.rodar(simulada, ecs.gravar_segredos, AMBIENTE, ["core-api"], False)
        gravado = json.loads(simulada.segredos["arn:segredo/core-api"])
        self.assertIn("BEGIN CERTIFICATE", gravado["TLS_CERTIFICADO"])
        self.assertNotIn("s1", saida)
        self.assertIn("sem mudança", self.rodar(simulada, ecs.gravar_segredos, AMBIENTE, ["core-api"], False))
        self.rodar(simulada, ecs.gravar_segredos, AMBIENTE, ["core-api"], True)
        renovado = json.loads(simulada.segredos["arn:segredo/core-api"])
        self.assertNotEqual(renovado["TLS_CHAVE"], gravado["TLS_CHAVE"])
        self.assertEqual(renovado["CORE_API_DB_PASSWORD"], "s1")

    def test_senhas_dos_dados_sao_geradas_uma_vez(self):
        simulada = AwsSimulada()
        simulada.segredos["arn:redis"] = "senha-do-redis"
        for _ in range(2):  # repetir não troca nada
            saida = self.rodar(simulada, ecs.gravar_segredos, AMBIENTE, ecs.APPS, False, DADOS)
        self.assertEqual(len(simulada.acoes("put-secret-value")), 5)
        gravado = json.loads(simulada.segredos["arn:segredo/reports-api"])
        self.assertEqual(gravado["REDIS_PASSWORD"], "senha-do-redis")
        self.assertRegex(gravado["REPORTS_MONGO_URI"], r"^mongodb://reports:\w{48}@docdb:27017/.*authSource=admin.*retryWrites=false")
        self.assertIn("sem mudança", saida)

    def test_deploy_so_pelo_github_actions(self):
        for acao in (["imagens", "core-api"], ["deploy", "core-api"], ["preparar-dados"]):
            simulada = AwsSimulada()
            with mock.patch.dict("os.environ", {"GITHUB_ACTIONS": ""}), mock.patch("sys.argv", ["ecs.py", *acao]), \
                    mock.patch.object(ecs, "aws", simulada), self.assertRaisesRegex(SystemExit, "GitHub Actions"):
                ecs.main()
            self.assertEqual(simulada.chamadas, [])

    def test_toda_a_infra_em_us_east_2(self):  # PRD RNF-011
        arquivos = ecs.executar("git", "-C", ecs.RAIZ, "ls-files", "-co", "--exclude-standard", "infra", ".github").split()
        for arquivo in (ecs.RAIZ / a for a in arquivos):
            if arquivo.suffix in (".tf", ".json", ".yml", ".yaml", ".example", ".tpl", ".sh") and arquivo.exists():
                regioes = set(re.findall(r"\b(?:sa|us|eu|ca|ap)-(?:north|south|east|west|central)+-\d", arquivo.read_text()))
                self.assertLessEqual(regioes, {"us-east-2"}, arquivo)

    def test_terraform_nao_define_conteineres(self):
        for arquivo in ecs.ECS.glob("*/*.tf"):
            self.assertNotRegex(arquivo.read_text(), "aws_ecs_(task_definition|service|task_set)", arquivo)

    def test_preparo_em_ordem_e_com_senha_da_replicacao_so_no_cdc(self):
        cdc = ecs.montar_preparo(PLATAFORMA, AMBIENTE, DADOS)
        self.assertEqual([(c["name"], c["essential"]) for c in cdc["containerDefinitions"]],
                         [("postgres", False), ("documentdb", False), ("rabbitmq", True)])
        self.assertIn("OUTBOX_CDC_DB_PASSWORD::", json.dumps(cdc))
        schedule = ecs.montar_preparo(PLATAFORMA, {**AMBIENTE, "OUTBOX_TYPE": "SCHEDULE"}, DADOS)
        self.assertNotIn("OUTBOX_CDC_DB_PASSWORD::", json.dumps(schedule))

    def test_preparo_dos_dados_informa_falha(self):
        simulada = AwsSimulada()
        self.assertIn("prontos", self.rodar(simulada, ecs.preparar_dados, AMBIENTE, DADOS))
        simulada.saidas_preparo = (0, 1, None)
        with self.assertRaisesRegex(ecs.Falha, r"documentdb, rabbitmq"):
            self.rodar(simulada, ecs.preparar_dados, AMBIENTE, DADOS)

    def test_corpo_vai_por_arquivo_e_nao_pela_linha_de_comando(self):
        def cli(comando, **_):
            caminho = comando[comando.index("--cli-input-json") + 1].removeprefix("file://")
            self.assertEqual(json.loads(Path(caminho).read_text()), {"SecretString": "s1"})
            self.assertEqual(Path(caminho).stat().st_mode & 0o077, 0)
            self.assertNotIn("s1", " ".join(comando))
            return mock.Mock(returncode=0, stdout="{}")
        with mock.patch.object(ecs.subprocess, "run", cli):
            ecs.aws("us-east-2", "secretsmanager", "put-secret-value", corpo={"SecretString": "s1"})


if __name__ == "__main__":
    unittest.main()
