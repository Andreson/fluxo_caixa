#!/usr/bin/env python3
"""Testa os manifestos de infra/k8s sem precisar de cluster: python3 infra/scripts/test_k8s.py"""
import json
import subprocess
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
        cls.camadas = {c: montar(c) for c in ("base", "overlays/local", "overlays/aws")}

    def do_tipo(self, camada, tipo):
        return {o["metadata"]["name"]: o for o in self.camadas[camada]
                if o["kind"] == tipo and o["metadata"].get("namespace") == "fluxo-caixa"}

    def test_so_frontend_e_apis_sao_expostos(self):
        for camada in self.camadas:
            with self.subTest(camada):
                (ingress,) = self.do_tipo(camada, "Ingress").values()
                rotas = {p["path"]: p["backend"]["service"]
                         for r in ingress["spec"]["rules"] for p in r["http"]["paths"]}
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
                    suspeitos = [c for c in o.get("data", {}) if "PASSWORD" in c or "SENHA" in c or "MONGO_URI" in c]
                    self.assertFalse(suspeitos, o["metadata"]["name"])

    def test_api_sem_pods_nao_cai_no_frontend(self):
        (traefik,) = [o for o in self.camadas["overlays/local"]
                      if o["kind"] == "Deployment" and o["metadata"]["name"] == "traefik"]
        self.assertIn("--providers.kubernetesIngress.allowEmptyServices=true",
                      traefik["spec"]["template"]["spec"]["containers"][0]["args"])


if __name__ == "__main__":
    unittest.main()
