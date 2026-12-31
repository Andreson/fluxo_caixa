# Tasks: Modo de publicação do outbox (CDC ou SCHEDULE)

**Input**: [spec.md](./spec.md), [plan.md](./plan.md) e [research.md](./research.md)

## Phase 1: Base

- [X] T001 Criar a publicação do CDC em backend/core-api/src/main/resources/db/migration/V5__publicacao_outbox_cdc.sql
- [X] T002 Criar o usuário do CDC em infra/postgres/usuario-cdc.sh e habilitar a replicação lógica em infra/docker-compose.yml
- [X] T003 Acrescentar OUTBOX_TYPE e OUTBOX_CDC_DB_PASSWORD em infra/.env.example, infra/scripts/preparar-ambiente.sh e infra/scripts/run-backend.sh

## Phase 2: US1 - Escolher o modo

- [X] T004 [US1] Criar EstrategiaOutbox e TipoOutbox em backend/producer-outbox-relay/src/main/java/br/com/fluxocaixa/relay/application/
- [X] T005 [US1] Mover a busca periódica para infrastructure/schedule/OutboxSchedule.java
- [X] T006 [US1] Selecionar o modo, publicar as métricas e a prontidão em infrastructure/ConfiguracaoOutbox.java e OutboxHealthIndicator.java
- [X] T007 [US1] Testar valores válidos, ausentes e inválidos em TipoOutboxTest.java e ConfiguracaoOutboxTest.java

## Phase 3: US2 - Publicar por CDC

- [X] T008 [US2] Publicar por ids em application/PublicarOutbox.java
- [X] T009 [US2] Ler a replicação lógica em infrastructure/cdc/OutboxCdc.java e LeitorPgoutput.java
- [X] T010 [US2] Testar as garantias comuns nos dois modos em OutboxScheduleIT.java e OutboxCdcIT.java
- [X] T011 [US2] Testar latência, rollback, queda da conexão, reserva e pré-requisitos em OutboxCdcIT.java

## Phase 4: US3 - Trocar de modo

- [X] T012 [US3] Testar a troca nos dois sentidos, os modos simultâneos e a ausência de slot após a parada em OutboxCdcIT.java

## Phase 5: US4 - Documentação e validação

- [X] T013 [US4] Atualizar PRD.md, CLAUDE.md, docs/diagrams/data/c2-containers.puml e os artefatos da spec 001
- [X] T014 [US4] Validar o quickstart no ambiente local, nos dois modos, com a coleção do Postman
