#!/usr/bin/env bash
# Devolve à consolidação os lançamentos que foram para a DLQ (D6).
# Uso: reprocessar-dlq.sh              só mostra o que há na fila
#      reprocessar-dlq.sh --confirmar  reprocessa
#
# Corrija a causa antes: o que falhar de novo volta à DLQ. O evento é publicado outra vez a partir do outbox,
# que é a fonte original, e só depois sai da DLQ; se algo parar no meio, nada se perde e repetir não duplica.
# Mensagens que não existem no outbox ficam na DLQ para análise.
set -euo pipefail
[ $# -eq 0 ] || [ "$*" = --confirmar ] || { echo "Uso: $0 [--confirmar]" >&2; exit 2; }
infra="$(cd "$(dirname "$0")/.." && pwd)"
set -a; . "$infra/.env"; set +a
exec python3 - "$infra/docker-compose.yml" "${1:-}" <<'PY'
import base64, collections, json, os, subprocess, sys, urllib.request, uuid

COMPOSE, CONFIRMAR = sys.argv[1], sys.argv[2] == "--confirmar"
API, DLQ = "http://localhost:15672/api", "consolidation.transactions.dlq"
CREDENCIAL = base64.b64encode(f"admin:{os.environ['RABBITMQ_ADMIN_PASSWORD']}".encode()).decode()


def rabbit(caminho, corpo=None):
    r = urllib.request.Request(f"{API}/{caminho}", data=json.dumps(corpo).encode() if corpo else None,
                               headers={"Authorization": f"Basic {CREDENCIAL}", "Content-Type": "application/json"})
    return json.load(urllib.request.urlopen(r, timeout=30))


def ler(quantidade, retirar):
    return rabbit(f"queues/%2F/{DLQ}/get", {"count": quantidade, "encoding": "base64",
                  "ackmode": "ack_requeue_false" if retirar else "ack_requeue_true"})


def sql(comando):
    return subprocess.run(["docker", "compose", "-f", COMPOSE, "exec", "-T", "postgres", "psql", "-v", "ON_ERROR_STOP=1",
                           "-U", "postgres", "-d", "fluxo_caixa", "-qAt"], input=comando, text=True, check=True,
                          capture_output=True).stdout.split()


def id_do_evento(m):
    try:
        return str(uuid.UUID(m["properties"].get("message_id", "")))
    except ValueError:
        return None


# Leitura pela própria fila: o contador da API de gestão demora alguns segundos para atualizar.
mensagens = ler(10_000, retirar=False)
if not mensagens:
    print("A DLQ está vazia.")
    sys.exit(0)
ids = {i for i in map(id_do_evento, mensagens) if i}
lista = ",".join(f"'{i}'" for i in ids)
conhecidos = set(sql(f"SELECT id FROM outbox_event WHERE id IN ({lista})")) if ids else set()
desconhecidas = sum(id_do_evento(m) not in conhecidos for m in mensagens)
print(f"Na DLQ: {len(mensagens)} mensagens; {len(conhecidos)} lançamentos a reprocessar; {desconhecidas} sem origem no outbox.")
for i in sorted(conhecidos):
    print(f"  evento {i}")
if not CONFIRMAR:
    print("Nada foi alterado. Para reprocessar: reprocessar-dlq.sh --confirmar")
    sys.exit(0)

if conhecidos:
    lista = ",".join(f"'{i}'" for i in conhecidos)
    sql(f"UPDATE outbox_event SET status = 'PENDING', retry_count = 0, next_attempt_at = now() WHERE id IN ({lista})")
    # Só depois de garantida a nova publicação. O que não veio do outbox volta para a DLQ.
    for _ in range(len(mensagens)):
        for m in ler(1, retirar=True):
            if id_do_evento(m) not in conhecidos:
                enviado = rabbit("exchanges/%2F/cashflow.dlx/publish", {
                    "routing_key": "consolidation.transactions", "properties": m["properties"],
                    "payload": m["payload"], "payload_encoding": "base64"})
                if not enviado["routed"]:
                    sys.exit("Uma mensagem sem origem não voltou à DLQ; verifique o RabbitMQ.")
print(f"{len(conhecidos)} lançamentos enviados para nova consolidação.")
PY
