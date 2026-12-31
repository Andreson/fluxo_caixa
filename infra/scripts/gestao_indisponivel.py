#!/usr/bin/env python3
"""Parte de teste-isolamento.sh: com o provedor fora do ar, a gestão de usuários responde 503 em segundos.

gestao_indisponivel.py preparar ARQUIVO   guarda um token de gerente.b em ARQUIVO
gestao_indisponivel.py conferir ARQUIVO   faz 12 consultas simultâneas e confere todas
"""
import json
import os
import ssl
import sys
import time
import urllib.error
import urllib.parse
import urllib.request
from concurrent.futures import ThreadPoolExecutor
from pathlib import Path

CONTEXTO = ssl.create_default_context(cafile=Path(__file__).resolve().parent.parent / "certs" / "ca.crt")
LIMITE_S = 6  # 2 s para conectar, 2 s para responder e folga


def preparar(arquivo):
    login = urllib.parse.urlencode({"grant_type": "password", "client_id": "postman", "username": "gerente.b",
                                    "password": "gerente.b-dev"}).encode()
    url = "https://localhost:9443/realms/fluxo-caixa/protocol/openid-connect/token"
    token = json.load(urllib.request.urlopen(url, login, context=CONTEXTO, timeout=30))["access_token"]
    with open(os.open(arquivo, os.O_WRONLY | os.O_CREAT | os.O_TRUNC, 0o600), "w") as f:
        f.write(token)


def consultar(token):
    inicio = time.monotonic()
    pedido = urllib.request.Request("https://localhost:5173/api/core/v1/users", headers={"Authorization": f"Bearer {token}"})
    try:
        situacao = urllib.request.urlopen(pedido, context=CONTEXTO, timeout=30).status
    except urllib.error.HTTPError as e:
        situacao = e.code
    return situacao, time.monotonic() - inicio


def conferir(arquivo):
    token = Path(arquivo).read_text()
    with ThreadPoolExecutor(12) as grupo:
        respostas = list(grupo.map(lambda _: consultar(token), range(12)))
    print(f"Gestão: situações {sorted({s for s, _ in respostas})}, a mais lenta em {max(t for _, t in respostas):.1f} s")
    return all(s == 503 and t < LIMITE_S for s, t in respostas)


if __name__ == "__main__":
    if sys.argv[1] == "preparar":
        preparar(sys.argv[2])
    elif not conferir(sys.argv[2]):
        sys.exit(1)
