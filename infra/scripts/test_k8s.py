#!/usr/bin/env python3
"""Testa os manifestos de infra/k8s sem precisar de cluster: python3 infra/scripts/test_k8s.py"""
import json
import os
import subprocess
import tempfile
import unittest
from pathlib import Path

K8S = Path(__file__).resolve().parent.parent / "k8s"
APPS = {"core-api", "reports-api", "producer-outbox-relay", "consumer-consolidation-data", "frontend"}
EXPOSTOS = {"/api/core": "core-api", "/api/reports": "reports-api", "/": "frontend"}


def montar(camada):
    yaml = subprocess.run(["kubectl", "kustomize", str(K8S / camada)], check=True, capture_output=True).stdout
    # Converte sem depender de biblioteca YAML e sem acessar um cluster.
    saida = subprocess.run(
        ["kubectl", "patch", "--local", "-f", "-", "--type=merge", "-p", "{}", "-o", "json"],
        check=True, input=yaml, capture_output=True).stdout.decode()
    itens, leitor, i = [], json.JSONDecoder(), 0
    while i < len(saida.rstrip()):
        objeto, i = leitor.raw_decode(saida, i)
        itens += objeto["items"] if objeto["kind"] == "List" else [objeto]
        while i < len(saida) and saida[i].isspace():
            i += 1
    return itens


class ManifestosTest(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.camadas = {c: montar(c) for c in ("base", "overlays/local", "overlays/homologacao", "overlays/aws")}

    def do_tipo(self, camada, tipo):
        return {o["metadata"]["name"]: o for o in self.camadas[camada]
                if o["kind"] == tipo and o["metadata"].get("namespace") == "fluxo-caixa"}

    def test_so_frontend_e_apis_sao_expostos(self):
        for camada in self.camadas:
            with self.subTest(camada):
                (ingress,) = self.do_tipo(camada, "Ingress").values()
                rotas = {p["path"]: p["backend"]["service"]
                         for r in ingress["spec"]["rules"] for p in r["http"]["paths"]}
                # No ambiente local, o MinIO faz o papel do S3 e só atende o caminho dos links assinados.
                if camada in ("overlays/local", "overlays/homologacao"):
                    self.assertEqual(rotas.pop("/fluxo-caixa-exportacoes"), {"name": "minio", "port": {"number": 9000}})
                self.assertEqual({c: s["name"] for c, s in rotas.items()}, EXPOSTOS)
                self.assertEqual({s["port"]["name"] for s in rotas.values()}, {"https"})
                for nome, servico in self.do_tipo(camada, "Service").items():
                    self.assertNotIn(servico["spec"].get("type"), ("NodePort", "LoadBalancer"), nome)

    def test_pods_restritos_com_sondas_e_limites(self):
        for camada in self.camadas:
            implantacoes = self.do_tipo(camada, "Deployment")
            self.assertEqual(set(implantacoes), APPS)
            for nome, d in implantacoes.items():
                with self.subTest(camada=camada, app=nome):
                    pod = d["spec"]["template"]["spec"]
                    app = pod["containers"][0]
                    self.assertTrue(pod["securityContext"]["runAsNonRoot"])
                    self.assertFalse(pod["automountServiceAccountToken"])
                    self.assertTrue(app["securityContext"]["readOnlyRootFilesystem"])
                    self.assertEqual(app["securityContext"]["capabilities"], {"drop": ["ALL"]})
                    self.assertTrue({"startupProbe", "livenessProbe", "readinessProbe"} <= app.keys())
                    self.assertIn("memory", app["resources"]["limits"])

    def test_escala_e_protecao_contra_interrupcao(self):
        for camada in ("base", "overlays/aws"):
            self.assertEqual(set(self.do_tipo(camada, "PodDisruptionBudget")), APPS)
            escalas = self.do_tipo(camada, "HorizontalPodAutoscaler")
            self.assertEqual(set(escalas), APPS)
            for nome, h in escalas.items():
                self.assertGreaterEqual(h["spec"]["minReplicas"], 2, nome)

    def test_memoria_reservada_cobre_a_meta_do_hpa(self):
        reserva = self.do_tipo("base", "Deployment")["core-api"]["spec"]["template"]["spec"]["containers"][0]["resources"]
        self.assertEqual(reserva["requests"]["memory"], reserva["limits"]["memory"])

    def test_nenhum_segredo_nos_manifestos(self):
        for camada, objetos in self.camadas.items():
            self.assertFalse([o for o in objetos if o["kind"] == "Secret"], camada)
            for o in objetos:
                if o["kind"] == "ConfigMap":
                    suspeitos = [c for c in o.get("data", {}) if any(n in c for n in ("PASSWORD", "SENHA", "SEGREDO", "MONGO_URI"))]
                    self.assertFalse(suspeitos, o["metadata"]["name"])

    def test_so_a_core_api_alcanca_a_administracao_do_provedor(self):
        for camada in ("overlays/local", "overlays/homologacao", "overlays/aws"):
            com_endereco = [o["metadata"]["name"].rsplit("-", 1)[0] for o in self.camadas[camada]
                            if o["kind"] == "ConfigMap" and "IDP_ADMIN_URL" in o.get("data", {})]
            self.assertEqual(com_endereco, ["core-api"], camada)
        self.assertIn("IDP_GESTAO_SEGREDO", (K8S / "base/segredos.exemplo.yaml").read_text())

    def test_api_sem_pods_nao_cai_no_frontend(self):
        (traefik,) = [o for o in self.camadas["overlays/local"]
                      if o["kind"] == "Deployment" and o["metadata"]["name"] == "traefik"]
        self.assertIn("--providers.kubernetesIngress.allowEmptyServices=true",
                      traefik["spec"]["template"]["spec"]["containers"][0]["args"])
        self.assertIn("--providers.kubernetesIngress.allowExternalNameServices=true",
                      traefik["spec"]["template"]["spec"]["containers"][0]["args"])

    def test_homologacao_usa_imagens_publicadas_sem_derrubar_a_versao_atual(self):
        for nome, d in self.do_tipo("overlays/homologacao", "Deployment").items():
            self.assertEqual(d["spec"]["template"]["spec"]["containers"][0]["image"],
                             f"ghcr.io/andreson/fluxo_caixa/{nome}:VERSAO")
            self.assertEqual(d["spec"]["strategy"]["rollingUpdate"], {"maxUnavailable": 0, "maxSurge": 1})


class ScriptNoMinikubeTest(unittest.TestCase):
    """Roda k8s-local.sh com comandos simulados: nenhum cluster é acessado."""

    def executar(self, docker, **ambiente):
        with tempfile.TemporaryDirectory() as pasta:
            registro = Path(pasta, "chamadas")
            for nome in ("docker", "minikube", "kubectl", "kind", "curl"):
                corpo = docker if nome == "docker" else "exit 1"
                Path(pasta, nome).write_text(f'#!/bin/bash\necho "{nome} $*" >> "{registro}"\n{corpo}\n')
                Path(pasta, nome).chmod(0o755)
            r = subprocess.run(["bash", str(K8S.parent / "scripts/k8s-local.sh")], capture_output=True, text=True,
                               env={**os.environ, "PATH": f"{pasta}:/usr/bin:/bin", "CLUSTER": "minikube", **ambiente})
            return r.returncode, r.stderr, registro.read_text() if registro.exists() else ""

    def test_sem_cluster_para_e_nao_cria_um(self):
        codigo, erro, chamadas = self.executar('[ "$1" = info ]')
        self.assertEqual(codigo, 1)
        self.assertIn("não cria um", erro)
        self.assertNotIn("minikube ", chamadas.replace("inspect minikube", ""))
        self.assertNotIn("compose", chamadas)

    def test_cluster_com_pouca_memoria_nao_e_alterado(self):
        codigo, erro, chamadas = self.executar('[ "$1" = info ] || echo 2054160384')
        self.assertEqual(codigo, 1)
        self.assertIn("1959 MB", erro)
        self.assertNotIn("compose", chamadas)

    def test_versao_precisa_ser_um_commit_completo(self):
        codigo, erro, chamadas = self.executar("exit 0", VERSAO="main; id")
        self.assertEqual((codigo, chamadas), (1, ""))
        self.assertIn("commit completo", erro)


if __name__ == "__main__":
    unittest.main()
