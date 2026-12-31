# Implementation Plan: Exportação do Extrato em PDF

**Branch**: `005-exportacao-pdf` | **Date**: 2026-12-31 | **Spec**: [spec.md](./spec.md)

## Summary

O pedido de exportação passa a aceitar o formato `PDF`, e o CSV continua sendo o padrão. A fila, a reserva dos jobs e as situações não mudam. O PDF é obtido por uma URL pré-assinada do armazenamento, que vence 15 minutos após a conclusão. Decisões P1 a P7 em [research.md](./research.md).

## Technical Context

**Language/Version**: Java 25 (backend); TypeScript 7.1.2 (frontend)

**Primary Dependencies**: as atuais, mais OpenPDF 4.0.1 e as fontes Liberation de `openpdf-fonts-extra`; o `S3Presigner` já vem no SDK da AWS

**Storage**: MongoDB (`jobs_exportacao.formato`, `controle_consolidacao.razaoSocial`) e S3 ou MinIO. No PostgreSQL, só uma permissão de leitura nova

**Testing**: JUnit 5, Testcontainers com MongoDB e MinIO reais, Vitest e Playwright; PDFBox só nos testes, para ler o PDF com outra biblioteca

**Target Platform**: Docker Compose, Kubernetes e ECS Fargate

**Project Type**: aplicação web (API e frontend)

**Performance Goals**: 95% dos extratos de até 5.000 lançamentos prontos em até 60 s (SC-002)

**Constraints**: leitura por cursor e escrita em disco, sem o extrato inteiro na memória; a `reports-api` não acessa o PostgreSQL

**Scale/Scope**: um formato novo, um endpoint novo e um campo novo no heartbeat

## Constitution Check

*Verificado antes da Phase 0 e de novo após a Phase 1, contra a constituição 2.3.0.*

| Princípio | Situação | Como é atendido |
| :--- | :---: | :--- |
| I. Imutabilidade | Passa | Só leitura de lançamentos |
| II. Registro disponível | Passa | Nenhuma chamada da `core-api`; a geração roda em segundo plano |
| III. Segregação | Passa | O nome da empresa chega pelo heartbeat, e não por consulta ao PostgreSQL (P3). `controle_consolidacao` é dado de controle da consolidação, já alimentado pelo heartbeat; as projeções continuam vindo só do outbox |
| IV. Idempotência | Passa | Reserva atômica do job, como no CSV; `BigDecimal` nos totais |
| V. Testes | Passa | MinIO e MongoDB reais; cobertura mínima de 80% |
| VI. Acesso mínimo | **Exceção** | O link do PDF dispensa login; ver abaixo |
| VII. Contratos e operação | Passa | OpenAPI regenerado, RFC 7807 e auditoria do pedido e do link |

### Exceção justificada: PDF baixado do bucket por URL pré-assinada

O navegador baixa o PDF direto do bucket, por decisão do solicitante. Isso afasta duas regras do Princípio VI:

- **JWT em toda chamada REST:** o download não é uma chamada às APIs e dispensa login. Obter o link continua exigindo JWT de Gerente da mesma empresa.
- **Só as APIs e o frontend expostos:** o armazenamento também passa a responder ao navegador, mas apenas a uma URL assinada e ainda válida. Sem assinatura, a resposta é `403`.

**Limites:** um só objeto, só leitura, no máximo 15 minutos após a conclusão, bucket privado, TLS, resposta com `no-store` e registro de quem obteve. **Alternativa recusada:** download pela API, como no CSV, que não atende ao pedido.

## Project Structure

### Documentation (this feature)

```text
specs/005-exportacao-pdf/
├── spec.md
├── plan.md
├── research.md
├── data-model.md
├── contracts/export-api.yaml
├── quickstart.md
└── tasks.md
```

### Source Code (repository root)

```text
backend/event-contracts/.../ConsolidationHeartbeat.java            # razaoSocial
backend/core-api/src/main/resources/db/migration/V8__*.sql         # permissão do relay
backend/producer-outbox-relay/.../PublicarHeartbeat.java
backend/consumer-consolidation-data/.../{ProcessarHeartbeat,ProjecoesRepository}.java
backend/reports-api/src/main/java/br/com/fluxocaixa/reports/
├── api/{controllers/ExportController,dto/ExportRequest,dto/ExportJobResponse,dto/ExportLinkResponse}.java
├── application/{dto/JobExportacao,dto/LinkTemporario,usecases/Exportacoes,usecases/ProcessarExportacoes}.java
├── domain/model/FormatoExportacao.java
└── infrastructure/{pdf/ExtratoPdf,pdf/model/CabecalhoPdf,storage/ArquivoStorage}.java
frontend/src/features/saldo/{ExportacaoPanel.tsx,api.ts}
frontend/vite.config.ts, infra/nginx/apis.conf, infra/k8s/overlays/local  # caminho do armazenamento
infra/ecs/terraform/exportacoes.tf                                         # idade máxima da assinatura
```

**Structure Decision**: a exportação continua na `reports-api`. O `ExtratoPdf` fica em `infrastructure/pdf`, porque depende de uma biblioteca; o domínio continua sem dependências.

## Configuração nova

| Variável | Uso |
| :--- | :--- |
| `S3_ENDPOINT_PUBLICO` | Endereço do armazenamento visto pelo navegador, usado só para assinar. Vazio usa o Amazon S3 |

## Ordem de implementação

1. **Base:** nome da empresa no heartbeat, formato no job e permissão do relay.
2. **Histórias 1 e 3:** geração do PDF e escolha do formato.
3. **História 2:** link temporário.
4. **Implantação:** Compose, Vite, Kubernetes, Terraform e documentação.

## Dependências e riscos

- **Ordem de implantação:** `core-api` (permissão), relay, consumidor e `reports-api`. O campo do heartbeat é opcional, então versões misturadas funcionam.
- **Métricas:** `Exportacoes` e `ProcessarExportacoes` também têm métricas de negócio, que devem ser preservadas.
- **Link compartilhado:** quem receber o link abre o arquivo durante o prazo (risco aceito na spec).
