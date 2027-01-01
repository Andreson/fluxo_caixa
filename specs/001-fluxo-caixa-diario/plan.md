# Implementation Plan: Controle de Fluxo de Caixa Diário

**Branch**: `001-fluxo-caixa-diario` | **Date**: 2026-12-30 | **Spec**: [spec.md](./spec.md)

**Input**: Feature specification from `/specs/001-fluxo-caixa-diario/spec.md`

## Summary

Registrar créditos, débitos e estornos com disponibilidade independente dos relatórios e exibir o saldo diário consolidado em até 60 s. A escrita usa PostgreSQL com outbox; um relay publica no RabbitMQ (por busca periódica ou CDC, ver [spec 002](../002-outbox-cdc-schedule/spec.md)); um consumidor idempotente mantém as projeções no MongoDB; a API de relatórios lê MongoDB e Redis. Uma sequência contígua por empresa e um heartbeat permitem informar "atualizado até" e "saldo incompleto" sem cruzar a fronteira entre os bancos.

Diagramas: [C1](../../docs/diagrams/data/c1-contexto.puml) e [C2](../../docs/diagrams/data/c2-containers.puml).

## Technical Context

**Language/Version**: Java 25 (backend); TypeScript 7.1.2 (frontend)

**Primary Dependencies**: Spring Boot 4.2.1, Spring Security Resource Server, Spring AMQP, Spring Data JPA e MongoDB, Flyway, springdoc 3.3.1, AWS SDK 2.61.10; React 19.3.1, Vite 8.4.6

**Storage**: PostgreSQL (escrita), MongoDB em replica set (leitura), Redis (cache), MinIO/S3 (CSV)

**Testing**: JUnit 5, Mockito, Testcontainers, JaCoCo; Vitest, Playwright e axe-core; k6

**Target Platform**: contêineres Linux; Docker Compose local e Kubernetes; AWS apenas documentada. Toda a infraestrutura na AWS fica em `us-east-2` (PRD RNF-011)

**Project Type**: aplicação web com quatro serviços de backend

**Performance Goals**: 50 consultas/s por 10 min, com até 5% de falhas e p95 de até 400 ms (500 ms com o cache desativado); 95% dos lançamentos visíveis em até 60 s

**Constraints**: registro independente da leitura; perda zero de lançamentos; serviços de leitura sem acesso ao PostgreSQL e vice-versa; telas a partir de 360 px, WCAG 2.2 AA e sessão de 30 min sem uso (D16 a D18)

**Scale/Scope**: 7 histórias, 4 telas (a de usuários veio na spec 006), 4 serviços. O PRD não informa volume; hipótese de dimensionamento e teste: 1.000 lançamentos por dia por empresa

## Constitution Check

*Verificado antes da Phase 0 e de novo após a Phase 1, contra a constituição 2.2.0.*

| Princípio | Situação | Como é atendido |
| :--- | :---: | :--- |
| I. Imutabilidade | Passa | Estorno como novo lançamento; trigger e permissões no banco (D10) |
| II. Registro disponível | Passa | `core-api` depende só do PostgreSQL e das chaves do IdP, mantidas em cache |
| III. Segregação | Passa | Projeções só por eventos do outbox. O heartbeat é metadado e nunca altera saldo (D1) |
| IV. Idempotência | Passa | Chave por empresa, deduplicação transacional e soma comutativa (D2, D7) |
| V. Testes | Passa | Unitários, integração, ponta a ponta e carga; JaCoCo reprova abaixo de 80% no domínio |
| VI. Acesso mínimo | Passa | JWT em JWS e TLS em toda chamada; perfil e empresa do token; credencial por serviço; download autenticado (D8, D9, D13 a D15) |
| VII. Contratos e observabilidade | Passa | OpenAPI, RFC 7807, `correlation_id` e métricas de atraso, outbox e DLQ |

Nenhuma violação.

## Project Structure

### Documentation (this feature)

```text
specs/001-fluxo-caixa-diario/
├── spec.md
├── plan.md
├── research.md
├── data-model.md
├── quickstart.md
├── contracts/
│   ├── core-api.yaml
│   ├── reports-api.yaml
│   └── events.schema.json
└── tasks.md              # gerado por /speckit-tasks
```

### Source Code (repository root)

```text
backend/
├── pom.xml
├── event-contracts/                # tipos das mensagens; sem regra de negócio
├── core-api/
├── producer-outbox-relay/
├── consumer-consolidation-data/
└── reports-api/
    # cada serviço: domain/, application/, infrastructure/ (e api/, quando houver REST), com subpacotes por papel (spec 003)
frontend/
├── src/{app,auth,features,shared}/
└── tests/{unit,e2e}/
infra/
├── docker-compose.yml
├── keycloak/                       # realm local com usuários de desenvolvimento
├── postgres/  mongo/  rabbitmq/    # usuários, permissões e topologia
├── k8s/{base,overlays/local}/
├── k6/
└── scripts/                        # reprocessar DLQ e reconstruir projeções
docs/
├── diagrams/                       # C1 e C2 em PlantUML
└── openapi/{core-api,reports-api}/swagger.yaml
```

**Structure Decision**: três pastas de código, conforme a constituição. As migrations Flyway ficam na `core-api`, dona do esquema. `event-contracts` é o único código compartilhado, para que produtor e consumidor não divirjam.

## Implementation Phases

1. **Fundação**: módulos Maven, frontend vazio, Compose, Keycloak, migrations, permissões e topologia.
2. **US1**: registro na `core-api`, com outbox e idempotência.
3. **US2**: relay, consumidor, heartbeat, consulta do saldo e cache. Fecha o primeiro fluxo completo.
4. **US3 e US4**: estorno e lançamento retroativo.
5. **US5 a US7**: filtros, exportação e categorias.
6. **Entrega**: Kubernetes, k6, testes de falha, `swagger.yaml` e `README.md` com custos.
7. **JWE (segundo MVP)**: cifrar o corpo do registro de lançamento (D14). Fora deste MVP por decisão do usuário em 2026-12-31.

As telas são construídas junto com a história que atendem, e não em uma fase separada.

## Risks

| Risco | Tratamento |
| :--- | :--- |
| Spring Boot 4.2 é recente e muda starters e serialização (Jackson 3) | Validar springdoc e Testcontainers já na fundação (D11) |
| Bloqueio por empresa limita registros simultâneos da mesma empresa | Transação curta; medir no teste de carga de registro |
| Eventos no outbox crescem sem expurgo | Aceito no MVP; necessário para reconstruir as projeções |
| JWE consumir tempo do fluxo principal | Adiado para o segundo MVP |
| DocumentDB pode divergir do MongoDB em transações e índices | Validar antes de escolher o serviço na AWS |

## Complexity Tracking

Não se aplica: nenhuma violação da constituição.
