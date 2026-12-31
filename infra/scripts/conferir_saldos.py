#!/usr/bin/env python3
"""Compara os saldos do MongoDB com a soma dos lançamentos do PostgreSQL, no ambiente local.

conferir_saldos.py                       0 se tudo for igual; 1 e a lista de diferenças, se não for
conferir_saldos.py --esperado gerente.a  JSON com os totais da empresa, para infra/k6/load-test-reports.js

É uma ferramenta de teste: os serviços nunca leem os dois bancos.
"""
import json
import subprocess
import sys
from decimal import Decimal
from pathlib import Path

COMPOSE = ["docker", "compose", "-f", str(Path(__file__).resolve().parent.parent / "docker-compose.yml"), "exec", "-T"]
EMPRESAS = {"a": "11111111-1111-4111-8111-111111111111", "b": "22222222-2222-4222-8222-222222222222"}


def executar(*comando):
    return subprocess.run(COMPOSE + list(comando), check=True, capture_output=True, text=True).stdout


def postgres(sql):
    return json.loads(executar("postgres", "psql", "-U", "postgres", "-d", "fluxo_caixa", "-Atc",
                               f"select coalesce(json_agg(t), '[]') from ({sql}) t"))


def esperado(usuario):
    return postgres(f"""
        select l.data_lancamento as data, l.tipo, m.codigo as meio, c.nome as categoria,
               (sum(l.valor) * 100)::bigint as total, count(*) as quantidade
        from lancamento_caixa l join categoria c on c.id = l.categoria_id
        join meio_pagamento m on m.id = l.meio_pagamento_id
        where l.empresa_id = '{EMPRESAS[usuario[-1]]}' group by 1, 2, 3, 4""")


def diferencas():
    linhas = postgres("""
        select empresa_id, data_lancamento as data, count(*) as n,
               coalesce(sum(valor) filter (where tipo = 'ENTRADA'), 0)::text as entradas,
               coalesce(sum(valor) filter (where tipo = 'SAIDA'), 0)::text as saidas
        from lancamento_caixa group by 1, 2 order by 1, 2""")
    certo, saldo = {}, {}
    for x in linhas:
        e, s = Decimal(x["entradas"]), Decimal(x["saidas"])
        saldo[x["empresa_id"]] = saldo.get(x["empresa_id"], Decimal(0)) + e - s
        certo[f'{x["empresa_id"]}#{x["data"]}'] = (e, s, saldo[x["empresa_id"]], x["n"])
    consulta = ('print(JSON.stringify(db.getSiblingDB("fluxo_caixa").saldo_diario_consolidado.find().toArray().map('
                'd => [d._id, `${d.totalEntradas}`, `${d.totalSaidas}`, `${d.saldoFechamento}`, `${d.quantidadeLancamentos}`])))')
    documentos = json.loads(executar(
        "mongo", "sh", "-c", 'mongosh --quiet -u root -p "$MONGO_INITDB_ROOT_PASSWORD" --eval "$1"', "sh", consulta))
    lido = {i: (Decimal(e), Decimal(s), Decimal(f), int(n)) for i, e, s, f, n in documentos}
    zero = (Decimal(0),) * 3 + (0,)
    return [(i, certo.get(i, zero), lido.get(i, zero)) for i in sorted(certo.keys() | lido.keys())
            if certo.get(i, zero) != lido.get(i, zero)]


if __name__ == "__main__":
    if sys.argv[1:2] == ["--esperado"]:
        print(json.dumps(esperado(sys.argv[2])))
        sys.exit(0)
    erros = diferencas()
    for chave, certo, lido in erros:
        print(f"{chave}: faltam {certo[3] - lido[3]} lançamentos; diferença no fechamento de R$ {certo[2] - lido[2]}")
    if not erros:
        print("Saldos iguais: diferença de R$ 0,00 em todos os dias.")
    sys.exit(1 if erros else 0)
