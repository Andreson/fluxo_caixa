#!/usr/bin/env python3
"""Confere no ambiente local o vencimento do link do PDF (spec 005, FR-012 a FR-016), em menos de 3 minutos.

O link do sistema vale 15 minutos. Para não esperar, o teste assina o mesmo endereço com os mesmos 900 s, mas com início
no passado, e o armazenamento o vê vencer em segundos. O prazo do sistema não muda.
Uso: infra/scripts/teste_link_pdf.py, com o Compose no ar (--profile apps). Só gera uma exportação da empresa A.
"""
import datetime
import hashlib
import hmac
import json
import pathlib
import signal
import ssl
import time
import urllib.error
import urllib.parse
import urllib.request

INFRA = pathlib.Path(__file__).resolve().parent.parent
RELATORIOS = "https://localhost:5173/api/reports/v1/reports/export"
LOGIN = "https://localhost:9443/realms/fluxo-caixa/protocol/openid-connect/token"
PRAZO = 900      # 15 minutos, em segundos
RESTANTE = 20    # quanto falta para o link antecipado vencer
LIMITE = 180     # o teste inteiro
TLS = ssl.create_default_context(cafile=INFRA / "certs" / "ca.crt")


def chamar(url, dados=None, token=None, metodo=None):
    cabecalhos = {"Authorization": f"Bearer {token}", "Content-Type": "application/json"} if token else {}
    try:
        with urllib.request.urlopen(urllib.request.Request(url, dados, cabecalhos, method=metodo), context=TLS, timeout=20) as r:
            return r.status, r.read()
    except urllib.error.HTTPError as e:
        return e.code, e.read()


def entrar(usuario):
    corpo = {"grant_type": "password", "client_id": "postman", "username": usuario, "password": f"{usuario}-dev"}
    return json.loads(chamar(LOGIN, urllib.parse.urlencode(corpo).encode())[1])["access_token"]


def antecipar(link, senha, inicio):
    """Assina de novo o mesmo endereço (AWS Signature V4), mudando só a data de início."""
    partes = urllib.parse.urlsplit(link)
    q = dict(urllib.parse.parse_qsl(partes.query))
    del q["X-Amz-Signature"]
    usuario, _, regiao, servico, fim = q["X-Amz-Credential"].split("/")
    escopo = f"{inicio:%Y%m%d}/{regiao}/{servico}/{fim}"
    q |= {"X-Amz-Date": f"{inicio:%Y%m%dT%H%M%SZ}", "X-Amz-Expires": str(PRAZO), "X-Amz-Credential": f"{usuario}/{escopo}"}
    consulta = urllib.parse.urlencode(sorted(q.items()), quote_via=urllib.parse.quote, safe="-_.~")
    pedido = f"GET\n{partes.path}\n{consulta}\nhost:{partes.netloc}\n\nhost\nUNSIGNED-PAYLOAD"
    texto = f"AWS4-HMAC-SHA256\n{q['X-Amz-Date']}\n{escopo}\n{hashlib.sha256(pedido.encode()).hexdigest()}"
    chave = f"AWS4{senha}".encode()
    for parte in (*escopo.split("/"), texto):
        chave = hmac.new(chave, parte.encode(), hashlib.sha256).digest()
    return f"{partes.scheme}://{partes.netloc}{partes.path}?{consulta}&X-Amz-Signature={chave.hex()}"


def conferir(nome, obtido, esperado):
    # O endereço nunca é mostrado: ele abre o arquivo sem login.
    print(f"{'ok   ' if obtido == esperado else 'FALHA'} {nome}: {obtido}", flush=True)
    if obtido != esperado:
        raise SystemExit(f"FALHOU: esperado {esperado}")


def main():
    signal.signal(signal.SIGALRM, lambda *_: (_ for _ in ()).throw(SystemExit(f"FALHOU: passou de {LIMITE} s")))
    signal.alarm(LIMITE)
    comeco = time.monotonic()
    senha = next(l.split("=", 1)[1].strip() for l in (INFRA / ".env").read_text().splitlines()
                 if l.startswith("MINIO_ROOT_PASSWORD="))
    gerente = entrar("gerente.a")
    hoje = (datetime.datetime.now(datetime.timezone.utc) - datetime.timedelta(hours=3)).date().isoformat()
    codigo, corpo = chamar(RELATORIOS, json.dumps({"format": "PDF", "start_date": hoje, "end_date": hoje}).encode(), gerente)
    conferir("pedido do PDF", codigo, 202)
    exportacao = f"{RELATORIOS}/{json.loads(corpo)['job_id']}"
    while (situacao := json.loads(chamar(exportacao, token=gerente)[1])["status"]) in ("PENDENTE", "PROCESSANDO"):
        time.sleep(1)
    conferir("geração", situacao, "CONCLUIDA")

    codigo, corpo = chamar(f"{exportacao}/download-link", b"", gerente)
    conferir("obter o link", codigo, 200)
    link, vencimento = json.loads(corpo)["url"], json.loads(corpo)["expires_at"]
    q = dict(urllib.parse.parse_qsl(urllib.parse.urlsplit(link).query))
    assinado = datetime.datetime.strptime(q["X-Amz-Date"] + "+0000", "%Y%m%dT%H%M%SZ%z")
    fim_do_link = assinado + datetime.timedelta(seconds=int(q["X-Amz-Expires"]))
    diferenca = (datetime.datetime.fromisoformat(vencimento) - fim_do_link).total_seconds()
    conferir("validade de no máximo 15 min", 0 < int(q["X-Amz-Expires"]) <= PRAZO, True)
    conferir("link e tela vencem juntos, com tolerância de 2 s", abs(diferenca) <= 2, True)
    conferir("abrir sem login", chamar(link)[0], 200)
    conferir("abrir sem assinatura", chamar(link.split("?")[0])[0], 403)
    conferir("link pedido pelo Operador", chamar(f"{exportacao}/download-link", b"", entrar("operador.a"))[0], 403)
    novo = json.loads(chamar(f"{exportacao}/download-link", b"", gerente)[1])["expires_at"]
    conferir("pedir de novo não renova o prazo", novo == vencimento, True)

    inicio = datetime.datetime.now(datetime.timezone.utc) - datetime.timedelta(seconds=PRAZO - RESTANTE)
    antigo = antecipar(link, senha, inicio)
    conferir(f"link de 15 min, a {RESTANTE} s do fim", chamar(antigo)[0], 200)
    time.sleep(RESTANTE + 2)
    codigo, corpo = chamar(antigo)
    conferir("o mesmo link, depois do fim", codigo, 403)
    conferir("recusado por ter vencido", b"expired" in corpo, True)
    print(f"PASSOU em {time.monotonic() - comeco:.0f} s")


if __name__ == "__main__":
    main()
