#!/usr/bin/env python3
"""Regra do projeto: cada contêiner tem o próprio workflow, que implanta só ele (infra/ecs/GITHUB.md)."""
import re
import unittest

import ecs
import ecs_conteineres
import ecs_observabilidade

PASTA = ecs.RAIZ / ".github" / "workflows"
BASES = {**{a: "_ecs-app" for a in ecs.APPS}, **{s: "_ecs-conteiner" for s in ecs_conteineres.SERVICOS}}
DEPLOYS = {a.stem.removeprefix("deploy-ecs-"): a.read_text() for a in PASTA.glob("deploy-ecs*.yml")}


class UmWorkflowPorConteinerTest(unittest.TestCase):
    def test_todo_conteiner_tem_o_proprio_workflow(self):
        # preparar-dados não é um serviço: é a tarefa única que prepara os bancos gerenciados.
        self.assertEqual(set(DEPLOYS), {*BASES, ecs_observabilidade.SERVICO, "preparar-dados"})
        self.assertEqual({p.name for p in (ecs.ECS / "manifestos").iterdir() if (p / "service.json").exists()},
                         {*BASES, ecs_observabilidade.SERVICO})

    def test_cada_workflow_implanta_so_o_seu_conteiner(self):
        for nome, base in BASES.items():
            with self.subTest(nome):
                texto = DEPLOYS[nome]
                self.assertIn(f"name: Deploy ECS - {nome}\n", texto)
                self.assertEqual(re.findall(r"uses: (\S+)", texto), [f"./.github/workflows/{base}.yml"])
                self.assertEqual(re.findall(r"^      (?:app|servico): (.+)$", texto, re.M), [nome])
                self.assertIn("secrets: inherit", texto)

    def test_imagem_do_ghcr_com_login_e_novas_tentativas(self):
        base = (PASTA / "_ecs-app.yml").read_text()
        for comando in ("entrar_no_ghcr\n", 'docker manifest inspect "$origem"', 'docker pull -q "$origem"', 'docker push -q "$destino"'):
            self.assertIn(f"tentar {comando}", base)
        # O workflow chamado não pode ter mais permissões que o chamador.
        for texto in (base, *(DEPLOYS[app] for app in ecs.APPS)):
            self.assertIn("packages: read", texto)
            self.assertIn("actions: read", texto)
        # Sem versão informada, busca o último commit da main com CI verde (não HEAD).
        self.assertIn("actions/workflows/ci.yml/runs?branch=main&event=push&status=success&per_page=1", base)
        self.assertNotIn("${VERSAO:-origin/main}", base)

    def test_aplicacoes_implantadas_a_cada_push_depois_do_ci(self):
        for app in ecs.APPS:
            relay = app == "producer-outbox-relay"  # usa as tabelas criadas pelas migrations da core-api
            with self.subTest(app):
                texto = DEPLOYS[app]
                self.assertEqual(re.findall(r"workflows: (.+)", texto), ['["Deploy ECS - core-api"]' if relay else "[CI]"])
                self.assertIn("branches: [main]", texto)
                for exigencia in ("conclusion == 'success'", f"event == '{'workflow_run' if relay else 'push'}'",
                                  "head_branch == 'main'", "head_repository.full_name == github.repository"):
                    self.assertIn(f"github.event.workflow_run.{exigencia}", texto)
        self.assertIn("name: CI\n", (PASTA / "ci.yml").read_text())
        # Bancos e serviços de apoio saem do ar no deploy: só pelo botão.
        for nome in set(DEPLOYS) - set(ecs.APPS):
            self.assertNotIn("workflow_run", DEPLOYS[nome], nome)

    def test_nenhum_workflow_oferece_escolha_ou_lote(self):
        for nome, texto in DEPLOYS.items():
            with self.subTest(nome):
                self.assertNotRegex(texto, r"type: choice|options:|matrix:|\btod[ao]s\b")

    def test_guarda_chuva_reimplanta_so_os_servicos_java(self):
        # Única exceção à regra de um workflow por contêiner, pedida para reimplantar as APIs juntas.
        texto = (PASTA / "umbrella-api-deploy.yml").read_text()
        java = [app for app in ecs.APPS if app != "frontend"]
        self.assertIn("name: UmbrellaApiDeploy\n", texto)
        self.assertEqual(re.findall(r"^      app: (.+)$", texto, re.M), java)
        self.assertEqual(re.findall(r"uses: (\S+)", texto), ["./.github/workflows/_ecs-app.yml"] * len(java))
        self.assertEqual(texto.count("secrets: inherit"), len(java))
        # Sem versão informada, o job resolver escolhe uma vez o último commit da main com CI verde.
        self.assertIn("actions/workflows/ci.yml/runs?branch=main&event=push&status=success&per_page=1", texto)
        self.assertEqual(texto.count("versao: ${{ needs.resolver.outputs.versao }}"), len(java))
        self.assertEqual(texto.count("needs: resolver\n"), len(java) - 1)
        self.assertEqual(texto.count("actions: read"), len(java) + 1)
        # O relay usa as tabelas criadas pelas migrations da core-api.
        self.assertRegex(texto, r"  producer-outbox-relay:\n(?:    #.*\n)?    needs: \[resolver, core-api\]\n")
        self.assertIn("if: ${{ !cancelled() && needs.core-api.result == 'success' }}", texto)
        self.assertEqual(texto.count("needs:"), len(java))
        self.assertNotRegex(texto, r"workflow_run:|schedule:|push:|type: choice|matrix:")
        # Fora ele, só os workflows de cada contêiner chamam as bases de deploy.
        chamam = {a.name for a in PASTA.glob("*.yml") if re.search(r"uses: \./\.github/workflows/_ecs-", a.read_text())}
        self.assertEqual(chamam, {"umbrella-api-deploy.yml", *(f"deploy-ecs-{nome}.yml" for nome in BASES)})

    def test_bases_sem_botao_em_homologacao_e_com_fila_por_conteiner(self):
        for base, entrada in (("_ecs-app", "app"), ("_ecs-conteiner", "servico")):
            texto = (PASTA / f"{base}.yml").read_text()
            self.assertNotIn("workflow_dispatch", texto)
            self.assertIn("environment: aws\n", texto)
            self.assertIn("github.ref == 'refs/heads/main'", texto)
            self.assertIn(f'group: "deploy-ecs-${{{{ inputs.{entrada} }}}}"', texto)

    def test_infraestrutura_e_producao_fora_do_ambiente_sem_aprovacao(self):
        # O ambiente "aws" é a homologação e não pede aprovação.
        protegidos = {p.name: "aws-infra" for p in PASTA.glob("terraform-*.yml")} | {"deploy-ecs-preparar-dados.yml": "producao"}
        for nome, ambiente in protegidos.items():
            with self.subTest(nome):
                texto = (PASTA / nome).read_text()
                self.assertEqual(re.findall(r"^\s*environment: (\S+)$", texto, re.M), [ambiente])


if __name__ == "__main__":
    unittest.main()
