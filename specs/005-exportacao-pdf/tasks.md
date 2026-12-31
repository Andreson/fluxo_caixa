# Tasks: Exportação do Extrato em PDF

**Input**: documentos de `/specs/005-exportacao-pdf/`

**Prerequisites**: plan.md, spec.md, research.md (P1 a P7), data-model.md, contracts/export-api.yaml, quickstart.md

**Tests**: obrigatórios (constituição, Princípio V).

- **[P]**: pode rodar em paralelo com as demais da fase
- **[Story]**: história atendida (US1 a US3)

## Phase 1: Setup

- [X] T001 Acrescentar OpenPDF e fontes, e PDFBox só para testes, em backend/pom.xml e backend/reports-api/pom.xml

## Phase 2: Foundational

**Purpose**: nome da empresa no lado de leitura (P3) e formato no job (P7)

- [X] T002 [P] Testar `razaoSocial` opcional no contrato em backend/event-contracts/src/test/java/br/com/fluxocaixa/events/EventSchemaTest.java
- [X] T003 Acrescentar `Heartbeat.razaoSocial` (data-model.md) a `ConsolidationHeartbeat` e a specs/001-fluxo-caixa-diario/contracts/events.schema.json
- [X] T004 Criar backend/core-api/src/main/resources/db/migration/V8__relay_le_razao_social.sql e ajustar backend/core-api/src/test/java/br/com/fluxocaixa/core/MigrationsIT.java
- [X] T005 Enviar o nome em `PublicarHeartbeat`, com teste em backend/producer-outbox-relay/src/test/java/br/com/fluxocaixa/relay/OutboxRelayIT.java
- [X] T006 Gravar `controle_consolidacao.razaoSocial` (data-model.md) em `ProcessarHeartbeat` e `ProjecoesRepository`, com teste em backend/consumer-consolidation-data/src/test/java/br/com/fluxocaixa/consolidation/ConsolidacaoIT.java
- [X] T007 Criar `FormatoExportacao` e acrescentar `jobs_exportacao.formato` (data-model.md) a `JobExportacao` e `JobExportacaoRepository`; job sem formato é CSV

**Checkpoint**: exportação em CSV igual à anterior.

## Phase 3: User Story 1 - Gerar e baixar em PDF (P1)

**Goal**: escolher o formato e gerar o PDF com os mesmos lançamentos do CSV

**Independent Test**: exportar o mesmo período nos dois formatos e comparar linhas e totais

- [X] T008 [P] [US1] Testar o conteúdo do PDF: linhas, totais, período vazio, texto longo, acentos e símbolo sem fonte, em backend/reports-api/src/test/java/br/com/fluxocaixa/reports/infrastructure/pdf/ExtratoPdfTest.java
- [X] T009 [US1] Implementar `ExtratoPdf` e `CabecalhoPdf` em backend/reports-api/src/main/java/br/com/fluxocaixa/reports/infrastructure/pdf/
- [X] T010 [US1] Gerar o formato pedido em `ProcessarExportacoes` e aceitar `format` em `ExportRequest`, com os mesmos dados do CSV e `jobs_exportacao.chaveArquivo` (data-model.md) conforme o formato, em backend/reports-api/src/main/java/br/com/fluxocaixa/reports/
- [X] T011 [US1] Testar CSV e PDF iguais, falha sem arquivo parcial e CSV funcionando com o PDF falhando em backend/reports-api/src/test/java/br/com/fluxocaixa/reports/api/ExportacaoPdfIT.java
- [X] T012 [US1] Escolher o formato no painel, com CSV inicial, em frontend/src/features/saldo/ExportacaoPanel.tsx e frontend/tests/unit/exportacao.test.tsx

## Phase 4: User Story 2 - Link de 15 minutos (P1)

**Goal**: baixar o PDF sem novo login, com prazo que não se renova

**Independent Test**: baixar com o link dentro do prazo e repetir depois dele

- [X] T013 [US2] Testar link válido, vencido, adulterado, usado para gravar e para outro arquivo, prazo mantido ao pedir de novo, `403`, `404`, `409`, `410`, auditoria e exclusão do arquivo vencido (FR-017) em backend/reports-api/src/test/java/br/com/fluxocaixa/reports/api/ExportacaoPdfIT.java
- [X] T014 [US2] Assinar `Link temporário.url` (data-model.md) em `ArquivoStorage` e configurar `S3_ENDPOINT_PUBLICO` em backend/reports-api/src/main/resources/application.yml
- [X] T015 [US2] Criar `POST /v1/reports/export/{jobId}/download-link`, com `Link temporário.expiraEm` (data-model.md) e OpenAPI completo, em `ExportController` e `Exportacoes`
- [X] T016 [US2] Baixar pelo link e mostrar vencimento e aviso em frontend/src/features/saldo/ExportacaoPanel.tsx
- [X] T017 [P] [US2] Levar `/fluxo-caixa-exportacoes/` ao MinIO, só para leitura, em infra/nginx/apis.conf, frontend/vite.config.ts, infra/docker-compose.yml e infra/k8s/overlays/local
- [X] T018 [P] [US2] Recusar assinatura com mais de 15 minutos em infra/ecs/terraform/exportacoes.tf, com teste

## Phase 5: User Story 3 - Pronto para imprimir (P2)

**Goal**: documento A4 que se explica sozinho

**Independent Test**: extrato de várias páginas com cabeçalho repetido e numeração

- [X] T019 [US3] Testar e implementar identificação, filtros por nome, emissão no fuso da empresa, cabeçalho repetido, "página X de Y" e estorno em `ExtratoPdfTest` e `ExtratoPdf`

## Phase 6: Polish

- [X] T020 Medir 20 gerações de 5.000 lançamentos e exigir 95% em até 60 s (SC-002) em `ExportacaoPdfIT`
- [X] T021 [P] Regenerar docs/openapi/reports-api/swagger.yaml e acrescentar o PDF a docs/postman
- [X] T022 [P] Atualizar PRD.md (RF-006), CLAUDE.md, README.md, a decisão D8 em specs/001-fluxo-caixa-diario/research.md e os diagramas em docs/diagrams/data
- [X] T023 [P] Procurar endereço assinado nos logs em infra/scripts/verificar-logs.sh
- [X] T024 Criar os testes de tela em frontend/tests/e2e/exportacao.spec.ts e frontend/tests/e2e/acessibilidade.spec.ts
- [X] T025 Executar os testes de tela e o quickstart no ambiente local atualizado e registrar em docs/validacao-exportacao-pdf.md
- [X] T026 [US2] Conferir o vencimento do link no ambiente local em até 3 minutos com infra/scripts/teste_link_pdf.py
- [X] T027 Tirar o endereço assinado do log de erros em infra/nginx/apis.conf (FR-019), com a recusa conferida em infra/scripts/verificar-logs.sh

## Dependencies

Phase 1 → Phase 2 → US1 → US2; US3 depende só de US1. T025 depende da atualização do ambiente local.
