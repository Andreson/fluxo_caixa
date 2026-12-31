# Implementation Plan: Modo de publicação do outbox (CDC ou SCHEDULE)

**Branch**: `002-outbox-cdc-schedule` | **Date**: 2026-12-31 | **Spec**: [spec.md](./spec.md)

## Summary

`OUTBOX_TYPE` escolhe como o `producer-outbox-relay` descobre eventos pendentes: busca periódica (`SCHEDULE`, padrão) ou replicação lógica do PostgreSQL (`CDC`). Os dois modos usam a mesma publicação no RabbitMQ. Decisões em [research.md](./research.md).

## Technical Context

**Language/Version**: Java 21 · **Dependencies**: Spring Boot 4.2.1 e driver JDBC do PostgreSQL 42.7, sem dependência nova · **Storage**: PostgreSQL 17 · **Testing**: JUnit 5 e Testcontainers

**Performance Goals**: no CDC, 95% dos eventos publicados em até 500 ms

**Constraints**: `core-api` e consumidores sem mudança; migrations existentes intocadas

## Constitution Check

*Verificado contra a constituição 2.2.0.*

| Princípio | Situação | Como é atendido |
| :--- | :---: | :--- |
| I. Imutabilidade | Passa | Nada muda em `lancamento_caixa` |
| II. Registro disponível | Passa | Slot temporário e limite de retenção: o CDC parado não enche o disco (C3) |
| III. Segregação | Passa | O CDC só descobre eventos do outbox; a entrega continua pelo RabbitMQ (C2) |
| IV. Idempotência | Passa | Ao menos uma vez, com o consumidor deduplicando |
| V. Testes | Passa | O mesmo conjunto de garantias roda nos dois modos, com serviços reais |
| VI. Acesso mínimo | Passa | Usuário próprio, sem acesso às tabelas; só o `id` é publicado pelo banco (C8) |
| VII. Observabilidade | Passa | Modo ativo, pendentes, atraso, retenção e prontidão |

Nenhuma violação.

## Estrutura

```text
backend/producer-outbox-relay/src/main/java/br/com/fluxocaixa/relay/
├── application/
│   ├── dto/TipoOutbox.java        # valores de OUTBOX_TYPE
│   └── usecases/
│       ├── EstrategiaOutbox.java  # interface dos modos
│       ├── PublicarOutbox.java    # publicação comum, por lotes reservados
│       └── PublicarHeartbeat.java # roda nos dois modos; uma instância por ciclo
└── infrastructure/
    ├── ConfiguracaoOutbox.java    # cria só o modo escolhido
    ├── OutboxHealthIndicator.java # prontidão
    ├── schedule/OutboxSchedule.java
    └── cdc/{OutboxCdc,LeitorPgoutput,model/CdcProperties}.java
backend/core-api/src/main/resources/db/migration/V5__publicacao_outbox_cdc.sql
backend/core-api/src/main/resources/db/migration/V6__controle_heartbeat.sql
infra/postgres/usuario-cdc.sh
```

## Configuração

| Variável | Uso |
| :--- | :--- |
| `OUTBOX_TYPE` | `SCHEDULE` (padrão) ou `CDC` |
| `OUTBOX_CDC_DB_URL` | Endereço direto do PostgreSQL para o CDC; sem valor, usa o do relay |
| `OUTBOX_CDC_DB_PASSWORD` | Senha do usuário `outbox_cdc`; só no modo CDC |

## Métricas

Por instância: `outbox_modo{tipo}`, `outbox_publicados_total`, `outbox_cdc_atraso_bytes` e `outbox_cdc_retido_bytes`. Globais, iguais em todas as instâncias (usar `max`, e não `sum`): `outbox_pendentes` e `outbox_falhos`.
