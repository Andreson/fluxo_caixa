#!/usr/bin/env python3
"""Barra um apply perigoso nos workflows do Terraform (docs/terraform-actions.md).

  terraform show -json ci.tfplan | conferir_plano.py RECURSO ACAO "CONFIRMACAO"

A aprovação no GitHub vem antes do plano, então quem aprova ainda não viu o resultado. Por isso:
  - state vazio exige "CRIAR RECURSO": pode ser o state que não foi levado para o S3, e tudo seria duplicado;
  - excluir ou recriar algo exige "EXCLUIR RECURSO".
Mostra só endereços de recursos, nunca valores.
"""
import json
import os
import sys


def contar_no_state(modulo):
    proprios = sum(r.get("mode") == "managed" for r in modulo.get("resources", []))
    return proprios + sum(contar_no_state(m) for m in modulo.get("child_modules", []))


def conferir(plano, recurso, acao, confirmacao):
    """Devolve o resumo e o motivo da recusa, ou None."""
    mudancas = [(r["address"], r["change"]["actions"]) for r in plano.get("resource_changes", []) if r["mode"] == "managed"]
    criados = [e for e, a in mudancas if a == ["create"]]
    alterados = [e for e, a in mudancas if a == ["update"]]
    excluidos = [e for e, a in mudancas if "delete" in a]
    existentes = contar_no_state(plano.get("prior_state", {}).get("values", {}).get("root_module", {}))
    resumo = [f"No state: {existentes}. Criar: {len(criados)}. Alterar: {len(alterados)}. Excluir ou recriar: {len(excluidos)}."]
    resumo += [f"- excluir ou recriar: {e}" for e in excluidos]

    recusa = None
    if acao == "apply":
        if criados and not existentes and confirmacao != f"CRIAR {recurso}":
            recusa = (f'O state está vazio. Se {recurso} já existe na AWS, leve o state para o S3 antes. '
                      f'Se é a primeira criação, digite "CRIAR {recurso}" no campo confirmar.')
        elif excluidos and confirmacao != f"EXCLUIR {recurso}":
            recusa = f'O plano exclui ou recria recursos. Se é o esperado, digite "EXCLUIR {recurso}" no campo confirmar.'
    return resumo, recusa


def main():
    recurso, acao, confirmacao = sys.argv[1:]
    resumo, recusa = conferir(json.load(sys.stdin), recurso, acao, confirmacao)
    print("\n".join(resumo))
    if arquivo := os.environ.get("GITHUB_STEP_SUMMARY"):
        with open(arquivo, "a") as saida:
            saida.write(f"### Plano de {recurso}\n\n" + "\n".join(resumo) + "\n\n")
    if recusa:
        print(f"::error::{recusa}")
        sys.exit(1)


if __name__ == "__main__":
    main()
