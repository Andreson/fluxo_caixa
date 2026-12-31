# Quickstart: alternar entre SCHEDULE e CDC

Qual modo usar: [resultados e recomendações](../../docs/decisoes/outbox-cdc.md).

## Preparar (uma vez)

```bash
infra/scripts/preparar-ambiente.sh          # acrescenta as variáveis que faltarem em infra/.env
docker compose -f infra/docker-compose.yml up -d --wait
# Só em ambiente criado antes do CDC; nos novos, o usuário já nasce com o banco:
docker compose -f infra/docker-compose.yml exec postgres bash /docker-entrypoint-initdb.d/usuario-cdc.sh
```

A publicação `outbox_cdc` é criada pela migration `V5`, quando a `core-api` inicia.

## Escolher o modo

```bash
OUTBOX_TYPE=CDC infra/scripts/run-backend.sh        # só nesta execução
OUTBOX_TYPE=SCHEDULE infra/scripts/run-backend.sh
```

Para fixar, altere `OUTBOX_TYPE` em `infra/.env`. Voltar para `SCHEDULE` não exige limpeza no banco.

## Conferir

```bash
curl -s localhost:9082/actuator/prometheus | grep '^outbox_'
curl -s localhost:9082/actuator/health/readiness
docker compose -f infra/docker-compose.yml exec postgres psql -U postgres -c 'SELECT slot_name, active FROM pg_replication_slots'
```

Em `CDC`, há um slot `outbox_cdc_…` ativo por instância; em `SCHEDULE`, nenhum.

## Várias instâncias

Com o backend no ar, acrescente outra instância do relay em um segundo terminal:

```bash
set -a; . infra/.env; set +a
OUTBOX_TYPE=CDC SPRING_PROFILES_ACTIVE=local SERVER_PORT=9092 \
  java -jar backend/producer-outbox-relay/target/producer-outbox-relay.jar
```

`outbox_publicados_total` nas portas 9082 e 9092 mostra quanto cada uma publicou.

## Se o CDC não ficar pronto

O log informa o que falta: `wal_level=logical`, a publicação ou a credencial. O serviço continua tentando e publica pela busca de segurança a cada 10 s, sem trocar de modo.
