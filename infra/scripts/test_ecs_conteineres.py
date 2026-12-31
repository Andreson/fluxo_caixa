#!/usr/bin/env python3
"""Testa os contêineres de homologação sem acessar a AWS: python3 infra/scripts/test_ecs_conteineres.py"""
import base64
import contextlib
import io
import json
import re
import subprocess
import tempfile
import unittest
from pathlib import Path
from unittest import mock

import ecs
import ecs_conteineres as alvo
from test_ecs import PLATAFORMA, AwsSimulada, conteiner

CONTEINERES = {
    **PLATAFORMA, "DOMINIO": "app.exemplo", "DOMINIO_INTERNO": "fluxo-caixa.interno", "EFS_ID": "fs-1",
    "apps": {s: {"REPOSITORIO": "1.dkr.ecr/fluxo-caixa/keycloak" if s == "keycloak" else None,
                 "EXECUTION_ROLE_ARN": f"arn:exec/{s}", "SEGREDO_ARN": f"arn:segredo/c-{s}", "LOG_GROUP": f"/ecs/{s}",
                 "SECURITY_GROUP": f"sg-{s}", "ACCESS_POINT_ID": f"ap-{s}", "REGISTRO_ARN": f"arn:registro/{s}",
                 "TARGET_GROUP_ARN": "arn:tg/keycloak" if s == "keycloak" else None} for s in alvo.SERVICOS}}
AMBIENTE = {"SERVICOS_CA_B64": base64.b64encode(b"BEGIN CERTIFICATE").decode(), "OUTBOX_TYPE": "SCHEDULE",
            "CACHE_HABILITADO": "true"}


def montar(ambiente=AMBIENTE):
    valores = alvo.valores(PLATAFORMA, CONTEINERES, ambiente)
    return {s: ecs.montar_tarefa(CONTEINERES, valores, s, "v1") for s in alvo.SERVICOS}


class ManifestosTest(unittest.TestCase):
    def setUp(self):
        self.tarefas = montar()
        self.servicos = {s: ecs.ler_manifesto(s, "service") for s in alvo.SERVICOS}

    def test_cabem_na_definicao_da_tarefa(self):
        for servico, tarefa in self.tarefas.items():
            self.assertLess(len(json.dumps(tarefa).encode()), 60_000, servico)

    def test_nunca_duas_tarefas_sobre_os_mesmos_dados(self):
        for nome, servico in self.servicos.items():
            limites = servico["deploymentConfiguration"]
            self.assertEqual((servico["desiredCount"], limites["minimumHealthyPercent"], limites["maximumPercent"]),
                             (1, 0, 100), nome)

    def test_so_o_keycloak_fica_atras_do_alb_e_nenhum_tem_ip_publico(self):
        self.assertEqual([s for s, d in self.servicos.items() if "loadBalancers" in d], ["keycloak"])
        for servico in self.servicos.values():
            self.assertEqual(servico["networkConfiguration"]["awsvpcConfiguration"]["assignPublicIp"], "DISABLED")

    def test_sem_root_sem_privilegios_e_com_sonda(self):
        for servico, tarefa in self.tarefas.items():
            self.assertIn("healthCheck", conteiner(tarefa), servico)
            for c in tarefa["containerDefinitions"]:
                self.assertNotIn(c["user"].split(":")[0], ("0", "root"), servico)
                self.assertEqual(c["linuxParameters"]["capabilities"], {"drop": ["ALL"]})

    def test_dados_no_efs_com_criptografia(self):
        com_dados = {s: t["volumes"][0]["efsVolumeConfiguration"] for s, t in self.tarefas.items() if "volumes" in t}
        self.assertEqual(set(com_dados), {"postgres", "mongo", "rabbitmq"})
        for servico, efs in com_dados.items():
            self.assertEqual(efs["transitEncryption"], "ENABLED")
            self.assertEqual(efs["authorizationConfig"]["accessPointId"], f"ap-{servico}")

    def test_nenhum_segredo_em_variavel_comum(self):
        for servico, tarefa in self.tarefas.items():
            for c in tarefa["containerDefinitions"]:
                nomes = [v["name"] for v in c["environment"]]
                self.assertFalse([n for n in nomes if re.search("PASSWORD|SENHA|MONGO_URI|CHAVE", n)], servico)
                self.assertTrue(all(s["valueFrom"].startswith("arn:segredo/") for s in c["secrets"]))

    def test_mesma_versao_do_ambiente_local(self):
        compose = (ecs.RAIZ / "infra/docker-compose.yml").read_text()
        for servico in ("postgres", "mongo", "redis"):
            imagem = conteiner(self.tarefas[servico])["image"].rsplit("/", 1)[1]
            self.assertIn(f"image: {imagem}\n", compose)
        self.assertIn("image: rabbitmq:4.1-", compose)
        self.assertIn(re.search("FROM (.+)", (alvo.KEYCLOAK / "Dockerfile").read_text())[1], compose)

    def test_realm_sem_o_que_so_serve_ao_ambiente_local(self):
        texto = alvo.realm("app.exemplo")
        realm = json.loads(texto)
        self.assertNotIn("localhost", texto)
        self.assertNotIn("-dev", texto)
        self.assertEqual([c["clientId"] for c in realm["clients"]], ["fluxo-caixa-web", "fluxo-caixa-gestao"])
        self.assertEqual(realm["clients"][0]["redirectUris"], ["https://app.exemplo/*"])

    def test_segredo_da_gestao_vem_da_core_api_e_nao_fica_no_realm(self):
        tarefa = conteiner(self.tarefas["keycloak"])
        self.assertIn("arn:segredo/core-api:IDP_GESTAO_SEGREDO::", [s["valueFrom"] for s in tarefa["secrets"]])
        self.assertIn('"secret":"${IDP_GESTAO_SEGREDO}"', alvo.realm("app.exemplo"))

    def test_senha_da_replicacao_so_no_modo_cdc(self):
        self.assertNotIn("valueFrom\": \"arn:segredo/producer-outbox-relay:OUTBOX_CDC", json.dumps(self.tarefas["postgres"]))
        cdc = montar({**AMBIENTE, "OUTBOX_TYPE": "CDC"})
        self.assertIn("arn:segredo/producer-outbox-relay:OUTBOX_CDC", json.dumps(cdc["postgres"]))


class AwsConteineres(AwsSimulada):
    def __init__(self, *args, preparo=0, **opcoes):
        super().__init__(*args, **opcoes)
        self.preparo = preparo

    def __call__(self, regiao, servico, acao, *argumentos, corpo=None):
        if acao == "list-tasks":
            return {"taskArns": ["arn:tarefa"]}
        if acao == "describe-tasks":
            return {"tasks": [{"containers": [{"name": "app"}, {"name": "preparar", "exitCode": self.preparo}]}]}
        return super().__call__(regiao, servico, acao, *argumentos, corpo=corpo)


class ComAwsSimulada(unittest.TestCase):
    def rodar(self, simulada, funcao, *argumentos):
        saida = io.StringIO()
        with mock.patch.object(ecs, "aws", simulada), mock.patch.object(alvo, "aws", simulada), \
                mock.patch.object(alvo, "versao_do_keycloak", lambda: "v1"), contextlib.redirect_stdout(saida):
            funcao(*argumentos)
        return saida.getvalue()


class DeployTest(ComAwsSimulada):
    def deploy(self, simulada, servico, ambiente=AMBIENTE):
        return self.rodar(simulada, alvo.deploy, PLATAFORMA, CONTEINERES, ambiente, servico)

    def test_implanta_so_o_servico_pedido(self):
        for servico in alvo.SERVICOS:
            simulada = AwsConteineres()
            self.deploy(simulada, servico)
            self.assertEqual([s["serviceName"] for s in simulada.acoes("create-service")], [servico])

    def test_deploy_exige_um_so_servico(self):
        for argumentos in (["deploy"], ["deploy", "postgres", "mongo"], ["imagens", "keycloak"]):
            simulada = AwsConteineres()
            with mock.patch("sys.argv", ["x", *argumentos]), mock.patch.object(alvo, "aws", simulada), \
                    contextlib.redirect_stderr(io.StringIO()), self.assertRaises(SystemExit) as saida:
                alvo.main()
            self.assertEqual(saida.exception.code, 2)
            self.assertEqual(simulada.chamadas, [])

    def test_preparo_com_erro_interrompe(self):
        with self.assertRaisesRegex(ecs.Falha, "preparo não concluído"):
            self.deploy(AwsConteineres(preparo=2), "postgres")

    def test_nada_muda_sem_a_imagem_ou_com_o_ambiente_errado(self):
        simulada = AwsConteineres(sem_imagem=["keycloak"])
        with self.assertRaisesRegex(ecs.Falha, "imagens"):
            self.deploy(simulada, "keycloak")
        with self.assertRaisesRegex(ecs.Falha, "ambiente"):
            self.deploy(simulada, "keycloak", ambiente={**AMBIENTE, "SERVICOS_CA_B64": ""})
        self.assertEqual({a for a, _ in simulada.chamadas}, {"describe-images"})

    def test_sem_cache_o_redis_e_recusado(self):
        simulada = AwsConteineres()
        with self.assertRaisesRegex(ecs.Falha, "CACHE_HABILITADO"):
            self.deploy(simulada, "redis", ambiente={**AMBIENTE, "CACHE_HABILITADO": "false"})
        self.assertEqual(simulada.chamadas, [])


class SegredosTest(ComAwsSimulada):
    def gravar(self, simulada, renovar=False):
        return self.rodar(simulada, alvo.gravar_segredos, PLATAFORMA, CONTEINERES, renovar)

    def test_repetir_nao_troca_e_renovar_so_troca_certificados(self):
        simulada = AwsConteineres()
        self.gravar(simulada)
        antes = {a: json.loads(s) for a, s in simulada.segredos.items()}
        self.gravar(simulada)
        self.assertEqual({a: json.loads(s) for a, s in simulada.segredos.items()}, antes)
        self.gravar(simulada, True)
        depois = json.loads(simulada.segredos["arn:segredo/c-postgres"])
        self.assertNotEqual(depois["TLS_CHAVE"], antes["arn:segredo/c-postgres"]["TLS_CHAVE"])
        self.assertEqual(depois["POSTGRES_PASSWORD"], antes["arn:segredo/c-postgres"]["POSTGRES_PASSWORD"])
        self.assertEqual(len({json.loads(simulada.segredos[f"arn:segredo/c-{s}"])["TLS_CA"] for s in alvo.SERVICOS}), 1)

    def test_tudo_o_que_as_tarefas_pedem_foi_gravado(self):
        simulada = AwsConteineres()
        saida = self.gravar(simulada)
        for tarefa in montar({**AMBIENTE, "OUTBOX_TYPE": "CDC"}).values():
            for c in tarefa["containerDefinitions"]:
                for segredo in c["secrets"]:
                    arn, campo = segredo["valueFrom"][:-2].rsplit(":", 1)
                    valor = json.loads(simulada.segredos[arn])[campo]
                    self.assertTrue(valor)
                    self.assertNotIn(valor, saida)

    def test_certificado_vale_para_o_nome_interno(self):
        certificado = alvo.gerar_certificados({"mongo": "mongo.fluxo-caixa.interno"})["mongo"]
        with tempfile.TemporaryDirectory() as pasta:
            ca, cert = Path(pasta, "ca"), Path(pasta, "cert")
            ca.write_text(certificado["TLS_CA"])
            cert.write_text(certificado["TLS_CERTIFICADO"])
            for nome in ("mongo.fluxo-caixa.interno", "localhost"):
                r = subprocess.run(["openssl", "verify", "-CAfile", ca, "-verify_hostname", nome, cert], capture_output=True)
                self.assertEqual(r.returncode, 0, r.stderr)

    def test_recusa_uri_de_outro_mongodb(self):
        simulada = AwsConteineres()
        simulada.segredos["arn:segredo/reports-api"] = json.dumps({"REPORTS_MONGO_URI": "mongodb://r:s@docdb:27017/x"})
        with self.assertRaisesRegex(ecs.Falha, "outro MongoDB"):
            self.gravar(simulada)
        self.assertEqual(simulada.acoes("put-secret-value"), [])

    def test_ambiente_serve_as_aplicacoes(self):
        simulada = AwsConteineres()
        self.gravar(simulada)
        with tempfile.TemporaryDirectory() as pasta:
            arquivo = Path(pasta, "ambiente.env")
            arquivo.write_text(self.rodar(simulada, alvo.mostrar_ambiente, PLATAFORMA, CONTEINERES))
            ambiente = ecs.ler_ambiente(arquivo)
        self.assertNotIn("PRIVATE", base64.b64decode(ambiente["SERVICOS_CA_B64"]).decode())
        tarefas = {a: ecs.montar_tarefa(PLATAFORMA, ambiente, a, "v1") for a in ecs.APPS}
        self.assertIn("db/dev", json.dumps(tarefas["core-api"]))
        gestao = conteiner(tarefas["core-api"])
        usados = {v["name"]: v["value"] for v in gestao["environment"]}
        self.assertEqual(usados["IDP_ADMIN_URL"], "https://keycloak.fluxo-caixa.interno:8443/auth/admin/realms/fluxo-caixa")
        self.assertEqual(usados["IDP_ADMIN_SSL_BUNDLE"], "servicos")
        for segredo in gestao["secrets"]:
            arn, campo = segredo["valueFrom"][:-2].rsplit(":", 1)
            self.assertTrue(json.loads(simulada.segredos[arn])[campo])
        relatorios = conteiner(tarefas["reports-api"])
        usados = {v["name"]: v["value"] for v in relatorios["environment"]}
        self.assertEqual((usados["SPRING_DATA_REDIS_SSL_BUNDLE"], usados["SPRING_MONGODB_SSL_BUNDLE"]), ("servicos", "mongo"))
        self.assertIn("BEGIN CERTIFICATE", usados["SPRING_SSL_BUNDLE_PEM_SERVICOS_TRUSTSTORE_CERTIFICATE"])


if __name__ == "__main__":
    unittest.main()
