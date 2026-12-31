#!/usr/bin/env python3
"""Deploy do ADOT Collector (awsemf + awsxray) no ECS Fargate.
Passo a passo em infra/ecs/observabilidade/README.md.

  ecs_observabilidade.py deploy   implanta ou atualiza o serviço adot-collector
  ecs_observabilidade.py remover  apaga o serviço adot-collector
"""
import argparse
import sys

import ecs
from ecs import Falha, aws, buscar_servico, esperar, ler_manifesto, ler_saida, preencher

SERVICO = "adot-collector"


def ler_observabilidade():
    return ler_saida("observabilidade", "deploy", "saidas-observabilidade.json")


def contexto_ecs(obs):
    return {**obs, "apps": {SERVICO: obs}}


def deploy(obs):
    regiao = obs["REGIAO"]
    tarefa_def = preencher(ler_manifesto(SERVICO, "task-definition"), obs)
    resposta = aws(regiao, "ecs", "register-task-definition", corpo=tarefa_def)
    arn = resposta["taskDefinition"]["taskDefinitionArn"]

    servico = preencher(ler_manifesto(SERVICO, "service"), {**obs, "TASK_DEFINITION_ARN": arn})
    ctx = contexto_ecs(obs)
    if buscar_servico(ctx, SERVICO):
        servico["service"] = servico.pop("serviceName")
        del servico["launchType"]
        del servico["desiredCount"]
        aws(regiao, "ecs", "update-service", corpo=servico)
    else:
        aws(regiao, "ecs", "create-service", corpo=servico)

    print(f"{SERVICO}: implantando {arn.rsplit('/', 1)[-1]}", flush=True)
    esperar(ctx, {SERVICO: arn})


def remover(obs):
    if input(f"Digite {SERVICO} para remover o coletor do cluster {obs['CLUSTER']}: ") != SERVICO:
        raise Falha("cancelado")
    if buscar_servico(contexto_ecs(obs), SERVICO):
        aws(obs["REGIAO"], "ecs", "delete-service", "--cluster", obs["CLUSTER"], "--service", SERVICO, "--force")
        print(f"{SERVICO}: removido")


def main():
    leitor = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    leitor.add_argument("acao", choices=["deploy", "remover"])
    opcoes = leitor.parse_args()
    try:
        if opcoes.acao == "deploy":
            ecs.exigir_actions()
        obs = ler_observabilidade()
        (deploy if opcoes.acao == "deploy" else remover)(obs)
    except Falha as e:
        sys.exit(f"FALHOU: {e}")


if __name__ == "__main__":
    main()
