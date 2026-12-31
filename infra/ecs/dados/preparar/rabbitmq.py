"""Aplica infra/rabbitmq/definitions.json pela API de gestão do Amazon MQ, que não carrega o arquivo na partida.

Pode ser repetido: também serve para aplicar senhas trocadas."""
import base64
import json
import os
import re
import urllib.error
import urllib.request
from urllib.parse import quote

URL, ADMIN = os.environ["RABBITMQ_URL"].rstrip("/"), "administrador"


def chamar(senha, metodo, caminho, corpo=None):
    pedido = urllib.request.Request(f"{URL}/api/{caminho}", method=metodo,
                                    data=None if corpo is None else json.dumps(corpo).encode())
    pedido.add_header("Authorization", "Basic " + base64.b64encode(f"{ADMIN}:{senha}".encode()).decode())
    pedido.add_header("Content-Type", "application/json")
    try:
        urllib.request.urlopen(pedido, timeout=20).close()
    except urllib.error.HTTPError as e:
        if e.code == 401:
            raise PermissionError(caminho) from None
        raise SystemExit(f"{metodo} {caminho}: {e.code} {e.read().decode()[:300]}")


senha = os.environ["ADMIN_DEFINITIVA"]
try:
    chamar(senha, "GET", "whoami")
except PermissionError:  # primeira execução
    chamar(os.environ["ADMIN_INICIAL"], "PUT", f"users/{ADMIN}", {"password": senha, "tags": "administrator"})

# O usuário admin do arquivo é só do ambiente local.
definicoes = json.loads(os.environ["DEFINICOES"])
for u in definicoes["users"]:
    if u["name"] != "admin":
        chamar(senha, "PUT", f"users/{u['name']}",
               {"password": os.environ[re.fullmatch("__(.+)__", u["password"])[1]], "tags": ""})
for p in definicoes["permissions"]:
    if p["user"] != "admin":
        chamar(senha, "PUT", f"permissions/%2F/{p['user']}", {c: p[c] for c in ("configure", "write", "read")})
for e in definicoes["exchanges"]:
    chamar(senha, "PUT", f"exchanges/%2F/{e['name']}",
           {c: e[c] for c in ("type", "durable", "auto_delete", "internal", "arguments")})
for q in definicoes["queues"]:
    chamar(senha, "PUT", f"queues/%2F/{q['name']}", {c: q[c] for c in ("durable", "auto_delete", "arguments")})
for b in definicoes["bindings"]:
    chamar(senha, "POST", f"bindings/%2F/e/{quote(b['source'])}/q/{quote(b['destination'])}",
           {"routing_key": b["routing_key"], "arguments": b["arguments"]})
print("RabbitMQ pronto")
