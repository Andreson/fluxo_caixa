#!/usr/bin/env python3
"""Testes dos workflows terraform-*.yml e da trava conferir_plano.py, sem conta AWS nem Terraform."""
import re
import unittest
from pathlib import Path

from conferir_plano import conferir

RAIZ = Path(__file__).resolve().parents[2]
WORKFLOWS = {a.name: a.read_text() for a in sorted((RAIZ / ".github/workflows").glob("terraform-*.yml"))}
# A região é fixa e o arquivo da plataforma é gerado pelo workflow.
NAO_EXPORTADAS = {"regiao", "plataforma_arquivo"}


def plano(existentes=0, **acoes):
    recursos = [{"mode": "managed"}] * existentes + [{"mode": "data"}]
    return {
        "prior_state": {"values": {"root_module": {"resources": [], "child_modules": [{"resources": recursos}]}}},
        "resource_changes": [{"address": n, "mode": "managed", "change": {"actions": a}} for n, a in acoes.items()],
    }


def variaveis(pasta):
    """Nome de cada variável do módulo e se ela tem valor padrão."""
    texto = "\n".join(a.read_text() for a in (RAIZ / pasta).glob("*.tf"))
    return {nome: bool(re.search(r"^\s+default\s*=", corpo, re.M))
            for nome, corpo in re.findall(r'^variable "(\w+)" \{(.*?)^\}', texto, re.S | re.M)}


class ConferirPlanoTest(unittest.TestCase):
    def recusa(self, dados, acao="apply", confirmacao=""):
        return conferir(dados, "ecs-dados", acao, confirmacao)[1]

    def test_state_vazio_exige_confirmacao(self):
        self.assertIn("CRIAR ecs-dados", self.recusa(plano(a=["create"])))
        self.assertIn("CRIAR ecs-dados", self.recusa(plano(a=["create"]), confirmacao="CRIAR cognito"))
        self.assertIsNone(self.recusa(plano(a=["create"]), confirmacao="CRIAR ecs-dados"))

    def test_exclusao_e_recriacao_exigem_confirmacao(self):
        for acoes in (["delete"], ["delete", "create"], ["create", "delete"]):
            self.assertIn("EXCLUIR ecs-dados", self.recusa(plano(3, a=acoes)))
            self.assertIsNone(self.recusa(plano(3, a=acoes), confirmacao="EXCLUIR ecs-dados"))

    def test_mudanca_comum_plan_e_destroy_passam(self):
        self.assertIsNone(self.recusa(plano(3, a=["create"], b=["update"], c=["no-op"])))
        self.assertIsNone(self.recusa(plano(a=["create"]), acao="plan"))
        self.assertIsNone(self.recusa(plano(3, a=["delete"]), acao="destroy", confirmacao="DESTRUIR ecs-dados"))

    def test_resumo_conta_so_recursos_gerenciados(self):
        resumo, _ = conferir(plano(2, a=["create"], b=["delete", "create"]), "x", "plan", "")
        self.assertEqual(resumo, ["No state: 2. Criar: 1. Alterar: 0. Excluir ou recriar: 1.", "- excluir ou recriar: b"])


class WorkflowsTest(unittest.TestCase):
    def test_variaveis_iguais_as_do_modulo(self):
        self.assertEqual(len(WORKFLOWS), 8)
        for nome, texto in WORKFLOWS.items():
            with self.subTest(nome):
                modulo = variaveis(re.search(r"DIRETORIO: (\S+)", texto)[1])
                exportadas = set(re.findall(r"exportar TF_VAR_(\w+)", texto))
                self.assertEqual(exportadas, set(modulo) - NAO_EXPORTADAS)
                exigidas = {v.lower() for v in re.findall(r"exigir TF_(\w+)", texto)}
                self.assertEqual(exigidas, {v for v, padrao in modulo.items() if not padrao} - NAO_EXPORTADAS)

    def test_state_separado_por_modulo(self):
        self.assertEqual(len({re.search(r"STATE_KEY: (\S+)", t)[1] for t in WORKFLOWS.values()}), 8)

    def test_trava_entre_o_plano_e_o_apply(self):
        for nome, texto in WORKFLOWS.items():
            with self.subTest(nome):
                ordem = [texto.index(p) for p in ("name: Planejar", "conferir_plano.py", "name: Aplicar")]
                self.assertEqual(ordem, sorted(ordem))
                self.assertIn("environment: aws-infra\n", texto)
                self.assertIn("github.ref == 'refs/heads/main'", texto)

    def test_dados_sensiveis_so_em_segredos(self):  # o repositório e os logs são públicos
        for nome, texto in WORKFLOWS.items():
            with self.subTest(nome):
                self.assertNotRegex(texto, r"vars\.TF_\w*(EMAIL|WEBHOOK|SENHA_TEMP|STATE_BUCKET|ROLE)")
                self.assertNotRegex(texto, r"output [^\n]*\n[^\n]*GITHUB_STEP_SUMMARY")

    def test_versoes_travadas(self):
        for pasta in {re.search(r"DIRETORIO: (\S+)", t)[1] for t in WORKFLOWS.values()} | {"infra/terraform-github"}:
            self.assertTrue((RAIZ / pasta / ".terraform.lock.hcl").exists(), pasta)


if __name__ == "__main__":
    unittest.main()
