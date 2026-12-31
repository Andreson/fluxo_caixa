#!/usr/bin/env python3
"""Testes do deploy do ADOT Collector, templates, alarmes, dashboards e runbooks, sem conta AWS."""
import json
import re
import unittest
from pathlib import Path
from unittest import mock

import ecs_observabilidade as obs

RAIZ_OBS = Path(__file__).resolve().parents[1] / "ecs" / "observabilidade"
RUNBOOK = Path(__file__).resolve().parents[2] / "docs" / "runbooks" / "observabilidade.md"

OBS = {
    "REGIAO": "us-east-2",
    "CLUSTER": "fluxo-caixa",
    "PREFIXO": "fluxo-caixa",
    "SUBNET_A": "subnet-a",
    "SUBNET_B": "subnet-b",
    "IMAGEM": "public.ecr.aws/aws-observability/aws-otel-collector:latest",
    "EXECUTION_ROLE_ARN": "arn:aws:iam::123456789012:role/fluxo-caixa-adot-execucao",
    "TASK_ROLE_ARN": "arn:aws:iam::123456789012:role/fluxo-caixa-adot-collector",
    "LOG_GROUP": "/ecs/fluxo-caixa/adot-collector",
    "SSM_CONFIG_ARN": "arn:aws:ssm:us-east-2:123456789012:parameter/fluxo-caixa/observabilidade/adot-config",
    "SECURITY_GROUP": "sg-adot",
    "REGISTRO_ARN": "arn:aws:servicediscovery:us-east-2:123456789012:service/srv-123",
}


class AwsSimulada:
    def __init__(self, existente=False):
        self.existente = existente
        self.chamadas = []
        self.ultima_td = None

    def __call__(self, _regiao, *args, corpo=None):
        acao = f"{args[0]}:{args[1]}"
        self.chamadas.append((acao, args, corpo))
        if acao == "ecs:register-task-definition":
            self.ultima_td = "arn:aws:ecs:us-east-2:123456789012:task-definition/fluxo-caixa-adot-collector:1"
            return {"taskDefinition": {"taskDefinitionArn": self.ultima_td}}
        if acao == "ecs:describe-services":
            if not self.existente:
                return {"services": []}
            return {"services": [{
                "status": "ACTIVE",
                "deployments": [{"taskDefinition": self.ultima_td, "rolloutState": "COMPLETED"}],
                "events": [],
            }]}
        if acao in ("ecs:create-service", "ecs:update-service"):
            self.existente = True
            return {"service": {"serviceName": obs.SERVICO}}
        return {}


class EcsObservabilidadeTest(unittest.TestCase):
    def test_deploy_so_pelo_github_actions(self):
        with mock.patch.dict("os.environ", {"GITHUB_ACTIONS": ""}), mock.patch("sys.argv", ["x", "deploy"]), \
                mock.patch.object(obs, "ler_observabilidade") as leitura, self.assertRaisesRegex(SystemExit, "GitHub Actions"):
            obs.main()
        leitura.assert_not_called()

    def test_manifestos_preenchem_sem_pendencias(self):
        td = obs.preencher(obs.ler_manifesto(obs.SERVICO, "task-definition"), OBS)
        svc = obs.preencher(obs.ler_manifesto(obs.SERVICO, "service"), {**OBS, "TASK_DEFINITION_ARN": "arn:td:1"})

        self.assertNotIn("${", json.dumps(td))
        self.assertNotIn("${", json.dumps(svc))
        self.assertEqual(td["runtimePlatform"]["cpuArchitecture"], "ARM64")
        self.assertEqual(td.get("volumes"), [{"name": "tmp"}])
        preparar = next(c for c in td["containerDefinitions"] if c["name"] == "preparar")
        self.assertFalse(preparar["essential"])
        self.assertEqual(preparar["user"], "0")
        self.assertEqual(preparar["command"], ["chmod", "1777", "/preparar/tmp"])
        self.assertEqual(preparar["mountPoints"], [{"sourceVolume": "tmp", "containerPath": "/preparar/tmp"}])
        conteiner = next(c for c in td["containerDefinitions"] if c["name"] == "adot-collector")
        self.assertTrue(conteiner["readonlyRootFilesystem"])
        self.assertEqual(conteiner["dependsOn"], [{"containerName": "preparar", "condition": "SUCCESS"}])
        self.assertEqual(conteiner.get("mountPoints"), [{"sourceVolume": "tmp", "containerPath": "/tmp"}])
        self.assertEqual(conteiner["healthCheck"]["command"], ["CMD", "/healthcheck"])
        self.assertEqual(conteiner["secrets"], [{"name": "AOT_CONFIG_CONTENT", "valueFrom": OBS["SSM_CONFIG_ARN"]}])
        self.assertEqual(svc["networkConfiguration"]["awsvpcConfiguration"]["assignPublicIp"], "DISABLED")

    def test_deploy_cria_servico_quando_ausente(self):
        simulada = AwsSimulada(existente=False)
        with mock.patch.object(obs, "aws", simulada), mock.patch.object(obs.ecs, "aws", simulada):
            obs.deploy(OBS)
        acoes = [c[0] for c in simulada.chamadas]
        self.assertIn("ecs:create-service", acoes)
        self.assertNotIn("ecs:update-service", acoes)

    def test_deploy_atualiza_servico_quando_existente(self):
        simulada = AwsSimulada(existente=True)
        with mock.patch.object(obs, "aws", simulada), mock.patch.object(obs.ecs, "aws", simulada):
            obs.deploy(OBS)
        updates = [c[2] for c in simulada.chamadas if c[0] == "ecs:update-service"]
        self.assertEqual(len(updates), 1)
        self.assertEqual(updates[0]["service"], obs.SERVICO)
        self.assertNotIn("launchType", updates[0])
        self.assertNotIn("desiredCount", updates[0])

    def test_remover_exige_confirmacao_e_apaga_servico(self):
        simulada = AwsSimulada(existente=True)
        with mock.patch.object(obs, "aws", simulada), mock.patch.object(obs.ecs, "aws", simulada), \
                mock.patch("builtins.input", return_value=obs.SERVICO):
            obs.remover(OBS)
        self.assertIn("ecs:delete-service", [c[0] for c in simulada.chamadas])

    def test_adot_config_template_cobre_apps_e_metricas_curadas(self):
        tpl = RAIZ_OBS / "adot-config.yaml.tpl"
        renderizado = tpl.read_text(encoding="utf-8")
        for chave, valor in {
            "cluster": "fluxo-caixa",
            "regiao": "us-east-2",
            "prefixo": "fluxo-caixa",
            "namespace_metricas": "FluxoCaixa/Aplicacao",
            "log_group_emf": "/aws/ecs/containerinsights/fluxo-caixa/prometheus",
            "intervalo_coleta": "30s",
        }.items():
            renderizado = renderizado.replace("${" + chave + "}", valor)

        self.assertIsNone(re.search(r"\$\{[^}]+\}", renderizado))
        tamanho = len(renderizado.encode("utf-8"))
        self.assertLessEqual(tamanho, 8192, "Configuração do ADOT excede o limite de 8 KB do SSM Advanced")
        if tamanho > 4096:
            adot_tf = (RAIZ_OBS / "adot.tf").read_text(encoding="utf-8")
            bloco = re.search(r'resource "aws_ssm_parameter" "adot_config" \{.*?\n\}', adot_tf, re.S)
            self.assertIsNotNone(bloco)
            self.assertRegex(
                bloco.group(0),
                r'(?m)^\s*tier\s*=\s*"Advanced"',
                'Configuração acima de 4 KB exige tier = "Advanced" no aws_ssm_parameter.adot_config',
            )
        self.assertRegex(renderizado, r"(?m)^  ecs_observer:\n(?:    .*\n)*?    task_definitions:\n")
        self.assertNotRegex(renderizado, r"(?m)^    services:\n")
        self.assertEqual(renderizado.count("container_name_pattern: '^app$'"), 4)
        for esperado in ("9081", "9082", "9083", "9084", "awsemf", "NoDimensionRollup", "awsxray", "FluxoCaixa/Aplicacao"):
            self.assertIn(esperado, renderizado)

        seletores = re.findall(r"-\s+'(\^[^']+\$)'", renderizado)
        for metrica in (
            "jvm_memory_used_bytes",
            "jvm_memory_max_bytes",
            "jvm_gc_pause_seconds_max",
            "jvm_threads_live_threads",
            "process_cpu_usage",
            "system_cpu_usage",
            "http_server_requests_seconds",
            "http_server_requests_seconds_bucket",
            "hikaricp_connections_active",
            "lancamentos_registrados_total",
            "lancamentos_estornados_total",
            "outbox_pendentes",
            "outbox_espera_seconds",
            "outbox_falhos",
            "outbox_publicados_total",
            "outbox_retentativas_total",
            "outbox_lote_duracao_seconds_max",
            "outbox_modo",
            "outbox_cdc_atraso_bytes",
            "outbox_cdc_retido_bytes",
            "consolidacao_atraso_seconds_max",
            "consolidacao_duracao_seconds_max",
            "consolidacao_dlq_total",
            "consolidacao_processados_total",
            "consolidacao_retentativas_total",
            "relatorio_cache_total",
            "exportacoes_solicitadas_total",
            "exportacoes_processadas_total",
            "exportacoes_duracao_seconds_max",
        ):
            self.assertTrue(
                any(re.search(s, metrica) for s in seletores),
                f"Métrica {metrica} não casou com nenhum seletor do awsemf",
            )

    def test_manifestos_java_enviam_traces_para_o_adot(self):
        raiz = Path(__file__).resolve().parents[1] / "ecs" / "manifestos"
        for app in ("core-api", "producer-outbox-relay", "consumer-consolidation-data", "reports-api"):
            td = json.loads((raiz / app / "task-definition.json").read_text(encoding="utf-8"))
            app_container = next(c for c in td["containerDefinitions"] if c["name"] == "app")
            env = {item["name"]: item["value"] for item in app_container["environment"]}
            self.assertEqual(env.get("OTEL_TRACING_ENABLED"), "true", app)
            self.assertEqual(
                env.get("OTEL_EXPORTER_OTLP_ENDPOINT"),
                "http://adot.observabilidade.${PREFIXO}.interno:4317",
                app,
            )
            self.assertEqual(env.get("OTEL_SAMPLING_PROBABILITY"), "0.1", app)

    def test_metricas_em_alarmes_e_dashboards_casam_com_adot(self):
        tpl = (RAIZ_OBS / "adot-config.yaml.tpl").read_text(encoding="utf-8")
        seletores = re.findall(r"-\s+'(\^[^']+\$)'", tpl)
        alarmes_tf = (RAIZ_OBS / "alarmes.tf").read_text(encoding="utf-8")
        dashboards_tf = (RAIZ_OBS / "dashboards.tf").read_text(encoding="utf-8")
        self.assertNotIn("metrics = flatten(", dashboards_tf)

        metricas_alarmes = set(re.findall(
            r'metric_name\s*=\s*"([^"]+)"\s*\n\s*namespace\s*=\s*var\.namespace_metricas',
            alarmes_tf,
        ))
        metricas_alarmes.update(re.findall(
            r'namespace\s*=\s*var\.namespace_metricas\s*\n\s*metric_name\s*=\s*"([^"]+)"',
            alarmes_tf,
        ))
        metricas_dashboards = set(re.findall(
            r'\[var\.namespace_metricas,\s*"([^"]+)"',
            dashboards_tf,
        ))
        todas = metricas_alarmes | metricas_dashboards
        self.assertGreaterEqual(len(todas), 20)
        for metrica in sorted(todas):
            self.assertTrue(
                any(re.search(s, metrica) for s in seletores),
                f"Métrica '{metrica}' em alarmes/dashboards não casa com seletores de adot-config.yaml.tpl",
            )

    def test_arquivos_tf_balanceados_em_us_east_2_e_sem_conteineres_ecs(self):
        for arquivo in sorted(RAIZ_OBS.glob("*.tf")):
            texto = arquivo.read_text(encoding="utf-8")
            # Remove strings entre aspas para evitar falso positivo com chaves/parênteses em regex/HCL
            limpo = re.sub(r'"(?:\\.|[^"\\])*"', '""', texto)
            self.assertEqual(limpo.count("{"), limpo.count("}"), f"Chaves desbalanceadas em {arquivo.name}")
            self.assertEqual(limpo.count("("), limpo.count(")"), f"Parênteses desbalanceados em {arquivo.name}")
            self.assertEqual(limpo.count("["), limpo.count("]"), f"Colchetes desbalanceados em {arquivo.name}")
            regioes = set(re.findall(r"\b(?:sa|us|eu|ca|ap)-(?:north|south|east|west|central)+-\d", texto))
            self.assertLessEqual(regioes, {"us-east-2"}, arquivo.name)
            self.assertNotRegex(texto, "aws_ecs_(task_definition|service|task_set)", arquivo.name)

    def test_ancoras_de_runbook_referenciadas_em_alarmes_existem(self):
        alarmes_tf = (RAIZ_OBS / "alarmes.tf").read_text(encoding="utf-8")
        referenciadas = set(re.findall(
            r"(?:docs/runbooks/observabilidade\.md|\$\{local\.runbook_base\})#([a-z0-9-]+)",
            alarmes_tf,
        ))
        self.assertGreaterEqual(len(referenciadas), 10)
        runbook_md = RUNBOOK.read_text(encoding="utf-8")
        existentes = set(re.findall(r'<a id="([a-z0-9-]+)"></a>', runbook_md))
        faltantes = referenciadas - existentes
        self.assertEqual(faltantes, set(), f"Âncoras ausentes em {RUNBOOK}: {sorted(faltantes)}")


if __name__ == "__main__":
    unittest.main()
