# Tasks: Controle de Fluxo de Caixa Diário

**Input**: documentos de `/specs/001-fluxo-caixa-diario/`

**Prerequisites**: plan.md, spec.md, research.md (D1 a D15), data-model.md, contracts/, quickstart.md

**Tests**: obrigatórios (constituição, Princípio V). Em cada história, escrever os testes primeiro e vê-los falhar antes de implementar.

**Organization**: tarefas agrupadas por história, para entrega e teste independentes.

## Format: `[ID] [P?] [Story] Description`

- **[P]**: pode rodar em paralelo, pois usa arquivos diferentes e não depende de tarefa incompleta da mesma fase
- **[Story]**: história atendida (US1 a US7)
- Restrições de campo citadas como `Entidade.campo` estão definidas em [data-model.md](./data-model.md)

---

## Phase 1: Setup

**Purpose**: estrutura dos projetos e ambiente local

- [x] T001 Criar o POM pai com Java 21, Spring Boot 4.2.1, springdoc 3.3.1, JaCoCo e os cinco módulos em backend/pom.xml
- [x] T002 Criar os POMs dos módulos em backend/event-contracts/pom.xml, backend/core-api/pom.xml, backend/producer-outbox-relay/pom.xml, backend/consumer-consolidation-data/pom.xml e backend/reports-api/pom.xml
- [x] T003 Configurar o perfil Maven `openapi`, que gera docs/openapi/{modulo}/swagger.yaml, em backend/pom.xml
- [x] T004 [P] Criar o projeto React, TypeScript e Vite, com Vitest, Playwright e lint, em frontend/package.json (lint com oxlint: o typescript-eslint ainda não aceita TypeScript 7)
- [x] T005 [P] Criar .gitignore na raiz, cobrindo builds, certificados e arquivos de ambiente, em .gitignore
- [x] T006 [P] Criar o script de certificados TLS de desenvolvimento em infra/scripts/gerar-certificados.sh
- [x] T007 Criar o Compose com PostgreSQL, MongoDB em replica set, RabbitMQ, Redis, MinIO e Keycloak, todos com healthcheck, em infra/docker-compose.yml
- [x] T008 [P] Criar o realm local com duas empresas, um operador e um gerente em cada, claim `empresa_id` e papéis em infra/keycloak/realm-fluxo-caixa.json
- [x] T009 [P] Criar a topologia (exchange, fila de consolidação, retry e DLQ) e um usuário por serviço em infra/rabbitmq/definitions.json
- [x] T010 [P] Criar usuários do PostgreSQL com privilégio mínimo por serviço em infra/postgres/init-usuarios.sh
- [x] T011 [P] Criar replica set, usuários e papéis do MongoDB, com privilégio mínimo por serviço, em infra/mongo/init-replica-usuarios.sh

**Checkpoint**: `docker compose up --wait` termina com todos os serviços saudáveis, e `mvn -f backend/pom.xml verify` compila.

---

## Phase 2: Foundational

**Purpose**: base compartilhada; bloqueia todas as histórias

- [x] T012 Criar a migration de cadastro em backend/core-api/src/main/resources/db/migration/V1__cadastros.sql, conforme data-model.md: `empresa.documento`, `empresa.fuso_horario`, `empresa_sequencia.ultima_sequencia`, `categoria.empresa_id`, `categoria.nome` e `meio_pagamento.codigo`
- [x] T013 Criar a migration de lançamentos em backend/core-api/src/main/resources/db/migration/V2__lancamento_caixa.sql, com a trigger de imutabilidade (D10), conforme data-model.md: `lancamento_caixa.empresa_id`, `lancamento_caixa.categoria_id`, `lancamento_caixa.meio_pagamento_id`, `lancamento_caixa.sequencia`, `lancamento_caixa.tipo`, `lancamento_caixa.status`, `lancamento_caixa.valor`, `lancamento_caixa.data_lancamento`, `lancamento_caixa.descricao`, `lancamento_caixa.estorno_de_id`, `lancamento_caixa.motivo_estorno`, `lancamento_caixa.chave_idempotencia`, `lancamento_caixa.hash_requisicao`, `lancamento_caixa.criado_em` e `lancamento_caixa.criado_por`
- [x] T014 Criar a migration de outbox, auditoria e permissões em backend/core-api/src/main/resources/db/migration/V3__outbox_auditoria_permissoes.sql, conforme data-model.md: `outbox_event.status`, `outbox_event.next_attempt_at`, `outbox_event.sequencia` e `log_auditoria.acao`
- [x] T015 Criar a carga fixa de meios de pagamento em backend/core-api/src/main/resources/db/migration/V4__meios_pagamento.sql, conforme data-model.md: `meio_pagamento.codigo`
- [x] T016 Criar a carga local de empresas e categorias, com os mesmos ids do Keycloak, em backend/core-api/src/main/resources/db/dev/R__empresas_categorias.sql
- [x] T017 Testar migrations, trigger de imutabilidade e permissões por usuário em backend/core-api/src/test/java/br/com/fluxocaixa/core/MigrationsIT.java
- [x] T018 [P] Criar os tipos das mensagens em backend/event-contracts/src/main/java/br/com/fluxocaixa/events/TransactionEvent.java e backend/event-contracts/src/main/java/br/com/fluxocaixa/events/ConsolidationHeartbeat.java, conforme contracts/events.schema.json
- [x] T019 Testar a serialização das mensagens contra contracts/events.schema.json em backend/event-contracts/src/test/java/br/com/fluxocaixa/events/EventSchemaTest.java
- [x] T020 [P] Testar a recusa de token adulterado, expirado, de outra audiência, com `alg: none`, e de perfil insuficiente em backend/core-api/src/test/java/br/com/fluxocaixa/core/api/SecurityIT.java
- [x] T021 Implementar validação do JWT (somente RS256), papéis e empresa do token na core-api em backend/core-api/src/main/java/br/com/fluxocaixa/core/infrastructure/security/SecurityConfig.java
- [X] T022 [P] Testar os mesmos casos de token e perfil na reports-api em backend/reports-api/src/test/java/br/com/fluxocaixa/reports/api/SecurityIT.java
- [X] T023 Implementar validação do JWT, exigência de GERENTE e empresa do token na reports-api em backend/reports-api/src/main/java/br/com/fluxocaixa/reports/infrastructure/security/SecurityConfig.java
- [x] T024 [P] Implementar erros RFC 7807 na core-api em backend/core-api/src/main/java/br/com/fluxocaixa/core/api/support/ProblemHandler.java
- [X] T025 [P] Implementar erros RFC 7807 na reports-api em backend/reports-api/src/main/java/br/com/fluxocaixa/reports/api/support/ProblemHandler.java
- [x] T026 [P] Implementar `correlation_id`, `traceparent` e `Cache-Control: no-store` na core-api em backend/core-api/src/main/java/br/com/fluxocaixa/core/infrastructure/web/RequestContextFilter.java
- [X] T027 [P] Implementar `correlation_id`, `traceparent` e `Cache-Control: no-store` na reports-api em backend/reports-api/src/main/java/br/com/fluxocaixa/reports/infrastructure/web/RequestContextFilter.java
- [X] T028 Configurar TLS, logs JSON sem dados financeiros, health probes e métricas dos quatro serviços em backend/core-api/src/main/resources/application.yml, backend/producer-outbox-relay/src/main/resources/application.yml, backend/consumer-consolidation-data/src/main/resources/application.yml e backend/reports-api/src/main/resources/application.yml
- [X] T029 [P] Configurar OpenAPI com esquema Bearer JWT em backend/core-api/src/main/java/br/com/fluxocaixa/core/infrastructure/openapi/OpenApiConfig.java e backend/reports-api/src/main/java/br/com/fluxocaixa/reports/infrastructure/openapi/OpenApiConfig.java
- [X] T030 [P] Implementar login OIDC com PKCE e contexto de perfil em frontend/src/auth/AuthProvider.tsx
- [X] T031 [P] Implementar o cliente HTTP com token, erros RFC 7807 e estado "situação não confirmada" em frontend/src/shared/api/httpClient.ts
- [X] T032 Implementar a tela de entrada, as rotas e a navegação por perfil em frontend/src/app/App.tsx
- [X] T033 Testar navegação e bloqueio de rotas por perfil em frontend/tests/unit/app.test.tsx
- [x] T133 Encerrar a sessão após 30 min sem uso, com aviso de 1 min e efeito em todas as abas (FR-029), em frontend/src/auth/{inatividade.ts,AvisoInatividade.tsx} e infra/keycloak/realm-fluxo-caixa.json
- [x] T134 [P] Testar inatividade, continuação e encerramento entre abas em frontend/tests/unit/inatividade.test.tsx
- [x] T135 Verificar WCAG 2.2 AA e ausência de rolagem horizontal em 360 px e 1280 px (NFR-011, NFR-012), em frontend/tests/e2e/acessibilidade.spec.ts; toda tela nova entra neste teste

**Checkpoint**: login funciona, APIs recusam tokens inválidos e o banco impede alterar ou apagar lançamentos.

---

## Phase 3: User Story 1 - Registrar crédito ou débito (Priority: P1)

**Goal**: registrar lançamentos com confirmação imediata, sem duplicidade e sem depender da leitura.

**Independent Test**: com consolidação e relatórios desligados, registrar lançamentos e ver todos confirmados na lista de recentes.

### Tests for User Story 1

- [x] T034 [P] [US1] Testar valor, tipo, data e descrição do lançamento em backend/core-api/src/test/java/br/com/fluxocaixa/core/domain/LancamentoTest.java
- [x] T035 [P] [US1] Testar contrato e códigos de `/v1/transactions`, `/v1/categories` (GET) e `/v1/payment-methods` contra contracts/core-api.yaml em backend/core-api/src/test/java/br/com/fluxocaixa/core/api/TransactionContractIT.java
- [x] T036 [P] [US1] Testar reenvio igual, conflito, envios simultâneos e reenvio após a meia-noite em backend/core-api/src/test/java/br/com/fluxocaixa/core/application/IdempotenciaIT.java
- [x] T037 [P] [US1] Testar gravação atômica de lançamento e outbox, com rollback, e sequência sem buracos sob concorrência em backend/core-api/src/test/java/br/com/fluxocaixa/core/application/RegistrarLancamentoIT.java
- [x] T038 [P] [US1] Testar isolamento entre empresas e lista de recentes por perfil em backend/core-api/src/test/java/br/com/fluxocaixa/core/api/LancamentosRecentesIT.java
- [x] T039 [P] [US1] Testar o formulário e o reenvio com a mesma chave em frontend/tests/unit/lancamentos.test.tsx

### Implementation for User Story 1

- [x] T040 [P] [US1] Implementar a entidade de domínio em backend/core-api/src/main/java/br/com/fluxocaixa/core/domain/model/Lancamento.java, conforme data-model.md: `lancamento_caixa.valor`, `lancamento_caixa.tipo`, `lancamento_caixa.status` e `lancamento_caixa.descricao`. Nesta fase, aceitar em `lancamento_caixa.data_lancamento` somente a data de hoje no fuso da empresa; a US4 libera os 7 dias
- [x] T041 [P] [US1] Implementar entidades JPA e repositórios de empresa, categoria, meio de pagamento e lançamento em backend/core-api/src/main/java/br/com/fluxocaixa/core/infrastructure/persistence/
- [x] T042 [US1] Implementar a sequência por empresa em backend/core-api/src/main/java/br/com/fluxocaixa/core/infrastructure/persistence/repositories/SequenciaRepository.java, conforme data-model.md: `empresa_sequencia.ultima_sequencia`
- [x] T043 [US1] Implementar a gravação do evento desnormalizado em backend/core-api/src/main/java/br/com/fluxocaixa/core/infrastructure/outbox/OutboxWriter.java, conforme data-model.md: `outbox_event.status` e `outbox_event.sequencia`
- [x] T044 [US1] Implementar o caso de uso com idempotência (D7) em backend/core-api/src/main/java/br/com/fluxocaixa/core/application/usecases/RegistrarLancamento.java, conforme data-model.md: `lancamento_caixa.chave_idempotencia` e `lancamento_caixa.hash_requisicao`
- [x] T045 [US1] Implementar a auditoria de lançamentos e acessos negados em backend/core-api/src/main/java/br/com/fluxocaixa/core/infrastructure/audit/AuditoriaWriter.java, conforme data-model.md: `log_auditoria.acao`
- [x] T046 [US1] Implementar POST e GET `/v1/transactions` em backend/core-api/src/main/java/br/com/fluxocaixa/core/api/controllers/TransactionController.java
- [x] T047 [US1] Implementar GET `/v1/categories` e GET `/v1/payment-methods` em backend/core-api/src/main/java/br/com/fluxocaixa/core/api/controllers/CadastroController.java
- [x] T048 [US1] Implementar a tela de novo lançamento em frontend/src/features/lancamentos/NovoLancamentoPage.tsx
- [x] T049 [US1] Implementar a tela de lançamentos recentes, sem saldo, em frontend/src/features/lancamentos/LancamentosRecentesPage.tsx
- [x] T136 [US1] Manter a pendência do lançamento não confirmado, avisar antes de sair e orientar na volta (FR-028) em frontend/src/features/lancamentos/pendencia.ts
- [x] T137 [US1] Testar registro e perda de resposta no navegador, só com o teclado, em frontend/tests/e2e/registro.spec.ts
- [x] T050 [US1] Gerar o contrato atualizado em docs/openapi/core-api/swagger.yaml

**Checkpoint**: registro completo e utilizável sem nenhum serviço de leitura.

---

## Phase 4: User Story 2 - Consultar o saldo diário consolidado (Priority: P1)

**Goal**: exibir o saldo por dia em até 60 s, informando até quando está atualizado e se está incompleto.

**Independent Test**: registrar um conjunto conhecido e comparar o saldo; parar o relay e ver `INCOMPLETO`.

### Tests for User Story 2

- [X] T051 [P] [US2] Testar publicação confirmada, RabbitMQ fora do ar, duas instâncias simultâneas e heartbeat em backend/producer-outbox-relay/src/test/java/br/com/fluxocaixa/relay/OutboxRelayIT.java
- [X] T052 [P] [US2] Testar abertura, fechamento, saldo negativo e dias posteriores em backend/consumer-consolidation-data/src/test/java/br/com/fluxocaixa/consolidation/domain/SaldoDiarioTest.java
- [X] T053 [P] [US2] Testar eventos duplicados, fora de ordem e simultâneos da mesma empresa, com resultado sempre igual, em backend/consumer-consolidation-data/src/test/java/br/com/fluxocaixa/consolidation/ConsolidacaoIT.java
- [X] T054 [P] [US2] Testar MongoDB fora do ar sem perda de mensagens e payload inválido na DLQ em backend/consumer-consolidation-data/src/test/java/br/com/fluxocaixa/consolidation/FalhasConsumoIT.java
- [X] T055 [P] [US2] Testar avanço da sequência contígua, lacunas e cálculo de `atualizadoAte` em backend/consumer-consolidation-data/src/test/java/br/com/fluxocaixa/consolidation/domain/ControleConsolidacaoTest.java
- [X] T056 [P] [US2] Testar contrato, dias sem movimento, limite de 90 dias, `INCOMPLETO`, cache e Redis fora do ar em backend/reports-api/src/test/java/br/com/fluxocaixa/reports/api/DailyBalanceIT.java
- [x] T057 [P] [US2] Testar saldo, aviso de incompleto e relatório indisponível sem mostrar zero em frontend/tests/unit/saldo-diario.test.tsx

### Implementation for User Story 2

- [X] T058 [P] [US2] Implementar a publicação do outbox com confirmação e nova tentativa em backend/producer-outbox-relay/src/main/java/br/com/fluxocaixa/relay/application/usecases/PublicarOutbox.java, conforme data-model.md: `outbox_event.status` e `outbox_event.next_attempt_at`
- [X] T059 [P] [US2] Implementar o heartbeat a cada 15 s por empresa ativa em backend/producer-outbox-relay/src/main/java/br/com/fluxocaixa/relay/application/usecases/PublicarHeartbeat.java
- [X] T060 [P] [US2] Implementar documentos e índices do MongoDB em backend/consumer-consolidation-data/src/main/java/br/com/fluxocaixa/consolidation/infrastructure/mongo/, conforme data-model.md: `saldo_diario_consolidado.empresaId`, `saldo_diario_consolidado.dataReferencia`, `totais_diarios._id`, `extrato_lancamentos._id` e `eventos_processados.processadoEm`
- [X] T061 [P] [US2] Implementar as regras de saldo e de sequência contígua em backend/consumer-consolidation-data/src/main/java/br/com/fluxocaixa/consolidation/domain/model/SaldoDiario.java e backend/consumer-consolidation-data/src/main/java/br/com/fluxocaixa/consolidation/domain/model/ControleConsolidacao.java
- [X] T062 [US2] Implementar a transação de consolidação na ordem definida em D2 em backend/consumer-consolidation-data/src/main/java/br/com/fluxocaixa/consolidation/application/usecases/ConsolidarLancamento.java
- [X] T063 [US2] Implementar o tratamento do heartbeat em backend/consumer-consolidation-data/src/main/java/br/com/fluxocaixa/consolidation/application/usecases/ProcessarHeartbeat.java
- [X] T064 [US2] Implementar o consumo com `ack` após o commit, espera em falha transitória e DLQ em falha permanente (D6) em backend/consumer-consolidation-data/src/main/java/br/com/fluxocaixa/consolidation/infrastructure/messaging/ConsolidacaoListener.java
- [X] T065 [US2] Implementar a consulta de saldo por dia, com dias sem movimento e atualidade, em backend/reports-api/src/main/java/br/com/fluxocaixa/reports/application/usecases/ConsultarSaldoDiario.java
- [X] T066 [US2] Implementar o cache de 10 s com retorno ao MongoDB em falha em backend/reports-api/src/main/java/br/com/fluxocaixa/reports/infrastructure/cache/RelatorioCache.java
- [X] T067 [US2] Implementar GET `/v1/reports/daily-balance`, por dia e sem filtros, em backend/reports-api/src/main/java/br/com/fluxocaixa/reports/api/controllers/ReportController.java
- [X] T068 [US2] Implementar a auditoria de acessos negados da leitura em backend/reports-api/src/main/java/br/com/fluxocaixa/reports/infrastructure/audit/AuditoriaLeituraWriter.java
- [x] T069 [US2] Implementar a tela de saldo com "atualizado até" e aviso de incompleto, abrindo com hoje e os 7 dias anteriores (FR-018), em frontend/src/features/saldo/SaldoDiarioPage.tsx
- [x] T070 [US2] Testar o fluxo de registro até o saldo no navegador em frontend/tests/e2e/registro-e-saldo.spec.ts
- [X] T071 [US2] Gerar o contrato atualizado em docs/openapi/reports-api/swagger.yaml

**Checkpoint**: primeiro fluxo completo, do registro ao saldo (escopo mínimo funcional do MVP).

---

## Phase 5: User Story 3 - Estornar um lançamento (Priority: P2)

**Goal**: o gerente corrige erros sem apagar o histórico.

**Independent Test**: estornar hoje um lançamento de ontem e conferir os dois dias.

### Tests for User Story 3

- [x] T072 [P] [US3] Testar tipo inverso, valor total, motivo obrigatório e recusa de segundo estorno e de estorno de estorno em backend/core-api/src/test/java/br/com/fluxocaixa/core/domain/EstornoTest.java
- [x] T073 [P] [US3] Testar contrato, `403` para operador, `404` entre empresas, categoria inativa e dois gerentes simultâneos em backend/core-api/src/test/java/br/com/fluxocaixa/core/api/EstornoIT.java
- [X] T074 [P] [US3] Testar o estorno consolidado antes e depois do original em backend/consumer-consolidation-data/src/test/java/br/com/fluxocaixa/consolidation/EstornoConsolidacaoIT.java

### Implementation for User Story 3

- [x] T075 [US3] Implementar o caso de uso em backend/core-api/src/main/java/br/com/fluxocaixa/core/application/usecases/EstornarLancamento.java, conforme data-model.md: `lancamento_caixa.estorno_de_id`, `lancamento_caixa.motivo_estorno` e `lancamento_caixa.status`
- [x] T076 [US3] Implementar POST `/v1/transactions/{id}/reverse` em backend/core-api/src/main/java/br/com/fluxocaixa/core/api/controllers/ReversalController.java
- [X] T077 [P] [US3] Marcar o original como estornado no extrato, em qualquer ordem de chegada, em backend/consumer-consolidation-data/src/main/java/br/com/fluxocaixa/consolidation/application/usecases/ConsolidarLancamento.java
- [x] T078 [P] [US3] Adicionar a ação de estorno com motivo, visível só ao gerente, em frontend/src/features/lancamentos/EstornoDialog.tsx
- [x] T079 [US3] Testar o estorno no navegador em frontend/tests/e2e/estorno.spec.ts
- [x] T080 [US3] Gerar o contrato atualizado em docs/openapi/core-api/swagger.yaml

**Checkpoint**: correções funcionam e o histórico permanece intacto.

---

## Phase 6: User Story 4 - Lançar com data retroativa (Priority: P2)

**Goal**: aceitar lançamentos de até 7 dias atrás e avisar que o saldo de dias encerrados mudou.

**Independent Test**: lançar com data de 3 dias atrás e conferir esse dia e os seguintes.

### Tests for User Story 4

- [x] T081 [P] [US4] Testar limites de hoje, 7 e 8 dias atrás e data futura, em fusos diferentes e na virada do dia, em backend/core-api/src/test/java/br/com/fluxocaixa/core/domain/JanelaRetroativaTest.java
- [X] T082 [P] [US4] Testar o recálculo do dia e dos seguintes, inclusive com dias sem movimento no intervalo, em backend/consumer-consolidation-data/src/test/java/br/com/fluxocaixa/consolidation/RetroativoIT.java
- [X] T083 [P] [US4] Testar o aviso de saldo alterado e a lista de causadores em backend/reports-api/src/test/java/br/com/fluxocaixa/reports/api/SaldoAlteradoIT.java

### Implementation for User Story 4

- [x] T084 [P] [US4] Liberar a janela de 7 dias em backend/core-api/src/main/java/br/com/fluxocaixa/core/domain/model/Lancamento.java, conforme data-model.md: `lancamento_caixa.data_lancamento`
- [X] T085 [P] [US4] Gravar `dataRegistro` e `retroativo` no extrato em backend/consumer-consolidation-data/src/main/java/br/com/fluxocaixa/consolidation/application/usecases/ConsolidarLancamento.java
- [X] T086 [P] [US4] Derivar dias alterados e lançamentos causadores (D4) em backend/reports-api/src/main/java/br/com/fluxocaixa/reports/application/usecases/ConsultarSaldoDiario.java
- [x] T087 [P] [US4] Permitir a escolha da data em frontend/src/features/lancamentos/NovoLancamentoPage.tsx
- [x] T088 [P] [US4] Exibir o aviso de saldo alterado e suas causas em frontend/src/features/saldo/SaldoAlteradoAviso.tsx

**Checkpoint**: esquecimentos podem ser lançados, e a mudança fica visível ao gerente.

---

## Phase 7: User Story 5 - Filtrar e agrupar o relatório (Priority: P2)

**Goal**: explicar o resultado por tipo, categoria, meio de pagamento, semana e mês.

**Independent Test**: aplicar cada filtro e agrupamento a um conjunto conhecido e comparar os totais.

### Tests for User Story 5

- [X] T089 [P] [US5] Testar filtros combinados, ausência de saldo com filtro, semanas e meses incompletos e totais por categoria em backend/reports-api/src/test/java/br/com/fluxocaixa/reports/api/FiltrosAgrupamentoIT.java
- [x] T090 [P] [US5] Testar filtros e agrupamento na tela em frontend/tests/unit/filtros-saldo.test.tsx

### Implementation for User Story 5

- [X] T091 [P] [US5] Implementar a consulta filtrada sobre `totais_diarios` em backend/reports-api/src/main/java/br/com/fluxocaixa/reports/application/usecases/ConsultarTotaisFiltrados.java
- [X] T092 [P] [US5] Implementar o agrupamento por semana e mês em backend/reports-api/src/main/java/br/com/fluxocaixa/reports/domain/model/AgrupadorPeriodo.java
- [X] T093 [US5] Adicionar filtros, `group_by` e GET `/v1/reports/by-category` em backend/reports-api/src/main/java/br/com/fluxocaixa/reports/api/controllers/ReportController.java
- [x] T094 [US5] Adicionar filtros e agrupamento à tela em frontend/src/features/saldo/FiltrosSaldo.tsx
- [X] T095 [US5] Gerar o contrato atualizado em docs/openapi/reports-api/swagger.yaml

**Checkpoint**: o gerente consegue explicar de onde vem o resultado.

---

## Phase 8: User Story 6 - Exportar o extrato em CSV (Priority: P3)

**Goal**: exportar o extrato sem bloquear o uso, com download restrito.

**Independent Test**: exportar um período conhecido e comparar as linhas com os lançamentos.

### Tests for User Story 6

- [X] T096 [P] [US6] Testar neutralização de fórmulas, valores negativos, acentos e arquivo só com cabeçalho em backend/reports-api/src/test/java/br/com/fluxocaixa/reports/domain/CsvWriterTest.java
- [X] T097 [P] [US6] Testar contrato, estados, falha sem arquivo parcial, retomada por outra instância, expiração e acesso de outra empresa em backend/reports-api/src/test/java/br/com/fluxocaixa/reports/api/ExportacaoIT.java

### Implementation for User Story 6

- [X] T098 [P] [US6] Implementar o documento e a reserva atômica de jobs em backend/reports-api/src/main/java/br/com/fluxocaixa/reports/infrastructure/mongo/repositories/JobExportacaoRepository.java, conforme data-model.md: `jobs_exportacao.status`, `jobs_exportacao.posseAte` e `jobs_exportacao.expiraEm`
- [X] T099 [P] [US6] Implementar a escrita do CSV em backend/reports-api/src/main/java/br/com/fluxocaixa/reports/domain/services/CsvWriter.java
- [X] T100 [P] [US6] Implementar o acesso ao armazenamento S3 e MinIO em backend/reports-api/src/main/java/br/com/fluxocaixa/reports/infrastructure/storage/ArquivoStorage.java
- [X] T101 [US6] Implementar processamento, expiração e exclusão dos arquivos em backend/reports-api/src/main/java/br/com/fluxocaixa/reports/application/usecases/ProcessarExportacoes.java
- [X] T102 [US6] Implementar solicitação, situação e download autenticado, com auditoria, em backend/reports-api/src/main/java/br/com/fluxocaixa/reports/api/controllers/ExportController.java
- [x] T103 [US6] Implementar solicitação, acompanhamento e download em frontend/src/features/saldo/ExportacaoPanel.tsx
- [x] T104 [US6] Testar a exportação no navegador em frontend/tests/e2e/exportacao.spec.ts
- [X] T105 [US6] Gerar o contrato atualizado em docs/openapi/reports-api/swagger.yaml

**Checkpoint**: o extrato pode ser entregue à contabilidade.

---

## Phase 9: User Story 7 - Manter categorias (Priority: P3)

**Goal**: criar e inativar categorias sem afetar o histórico.

**Independent Test**: criar, usar e inativar uma categoria e conferir o relatório passado.

### Tests for User Story 7

- [x] T106 [P] [US7] Testar nome repetido, inativação repetida, uso de categoria inativa e isolamento entre empresas em backend/core-api/src/test/java/br/com/fluxocaixa/core/api/CategoriaIT.java

### Implementation for User Story 7

- [x] T107 [US7] Implementar criação e inativação, com auditoria, em backend/core-api/src/main/java/br/com/fluxocaixa/core/application/usecases/ManterCategorias.java, conforme data-model.md: `categoria.nome` e `categoria.empresa_id`
- [x] T108 [US7] Implementar POST `/v1/categories` e POST `/v1/categories/{id}/deactivate` em backend/core-api/src/main/java/br/com/fluxocaixa/core/api/controllers/CadastroController.java
- [x] T109 [US7] Adicionar criação e inativação à tela de novo lançamento em frontend/src/features/lancamentos/CategoriasDialog.tsx
- [x] T110 [US7] Gerar o contrato atualizado em docs/openapi/core-api/swagger.yaml

**Checkpoint**: todas as histórias funcionam de forma independente.

---

## Phase 10: Polish & Cross-Cutting Concerns

**Purpose**: validação de resiliência e desempenho, implantação e documentação

- [x] T111 [P] Criar as imagens dos serviços e do frontend, com Java 21 e usuário não root, em backend/Dockerfile e frontend/Dockerfile
- [x] T112 Adicionar os quatro serviços e o frontend ao ambiente em infra/docker-compose.yml
- [x] T113 Criar os manifestos dos workloads (Deployment, Service, ConfigMap, Secret de exemplo, probes, HPA e PDB) em infra/k8s/base/
- [x] T114 Criar o Ingress com TLS, limite de requisições e somente frontend e APIs expostos em infra/k8s/base/ingress.yaml
- [x] T115 Criar a variação para cluster local em infra/k8s/overlays/local/kustomization.yaml
- [X] T116 Criar o teste de falha: 30 min sem leitura, retorno e diferença de R$ 0,00 em até 15 min (SC-001 e SC-002), em infra/scripts/teste-isolamento.sh
- [X] T117 [P] Criar o teste de carga dos relatórios (50 consultas/s, 10 min, valores conferidos) em infra/k6/load-test-reports.js
- [X] T118 [P] Criar o teste de carga do registro, medindo o bloqueio por empresa, em infra/k6/load-test-transactions.js
- [X] T119 [P] Criar o reprocessamento da DLQ em infra/scripts/reprocessar-dlq.sh
- [X] T120 [P] Criar a reconstrução das projeções a partir do outbox em infra/scripts/reconstruir-projecoes.sh
- [X] T121 [P] Criar alertas de atraso da consolidação, outbox pendente e DLQ em infra/observabilidade/alertas.yml
- [X] T122 [P] Criar a verificação de que valores e descrições não aparecem nos logs (NFR-009) em infra/scripts/verificar-logs.sh
- [X] T123 Executar os cenários 1 a 13 do quickstart e registrar os resultados em docs/validacao-mvp.md
- [X] T124 Escrever o README com arquitetura, decisões, execução, geração do swagger.yaml, arquitetura de transição e estimativa de custos AWS em README.md

**Checkpoint**: MVP completo. A fase seguinte é opcional e pode ficar para o segundo MVP sem afetar o restante.

---

## Phase 11: JWE no registro de lançamento (segundo MVP, fora do escopo atual)

**Purpose**: demonstrar criptografia de mensagem (NFR-010, D14). Iniciar somente com a Phase 10 concluída.

- [ ] T125 [P] Testar JWE válido, adulterado, `kid` desconhecido, algoritmo recusado, rotação, reenvio idempotente e os três modos em backend/core-api/src/test/java/br/com/fluxocaixa/core/api/JweRegistroIT.java
- [ ] T126 Implementar chaves, rotação e decifragem em backend/core-api/src/main/java/br/com/fluxocaixa/core/infrastructure/crypto/JweDecryptor.java
- [ ] T127 Implementar GET `/v1/encryption-keys` em backend/core-api/src/main/java/br/com/fluxocaixa/core/api/controllers/EncryptionKeyController.java
- [ ] T128 Aceitar `application/jose` conforme o modo configurado em backend/core-api/src/main/java/br/com/fluxocaixa/core/infrastructure/crypto/JweMessageConverter.java
- [ ] T129 Cifrar o registro no navegador em frontend/src/shared/crypto/jwe.ts
- [ ] T130 Testar a cifragem no frontend em frontend/tests/unit/jwe.test.ts
- [ ] T131 Gerar o contrato atualizado em docs/openapi/core-api/swagger.yaml
- [ ] T132 Documentar ameaça coberta, limites e critérios para ampliar o uso em docs/decisoes/jwe.md

---

## Dependencies & Execution Order

```text
Setup -> Foundational -> US1 -> US2 -> US3, US4, US5, US6 -> Polish; JWE no segundo MVP
                          └---> US7
```

- **US1** depende só da base.
- **US2** usa os lançamentos da US1.
- **US3, US4, US5 e US6** dependem da US2 e são independentes entre si. US3 e US4 alteram `ConsolidarLancamento.java`; não as execute ao mesmo tempo nesse arquivo.
- **US7** depende só da US1.
- Dentro de cada história: testes, domínio, casos de uso, API e tela.

## Parallel Example

```text
US1, testes:         LancamentoTest, TransactionContractIT, IdempotenciaIT, RegistrarLancamentoIT
US2, implementação:  PublicarOutbox, PublicarHeartbeat, documentos MongoDB, regras de saldo
Depois da US2:       US5 e US6 podem seguir em paralelo com US3 ou US4
```

## Implementation Strategy

1. **MVP inicial**: Setup, Foundational, US1 e US2. A US1 sozinha já registra, mas o escopo mínimo exige também a consulta do saldo.
2. **Incrementos**: US3 e US4, depois US5, US6 e US7. Validar cada checkpoint antes de seguir.
3. **Resiliência e operação**: Phase 10, com isolamento de falhas, carga e documentação.
4. **JWE**: segundo MVP (decidido em 2026-12-31).
