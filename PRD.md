# PRD — Sistema de Controle de Fluxo de Caixa Diário

> **Versão:** 1.9 (documento alinhado ao sistema construído em 2026-12-31; outbox lido por busca periódica ou CDC, conforme `OUTBOX_TYPE`; projeções alimentadas por outbox + RabbitMQ, sem Kafka/Debezium; decisões de alinhamento de 2026-12-30; detalhes em `specs/001-fluxo-caixa-diario/spec.md`)  
> **Status:** MVP implementado e validado (`docs/validacao-mvp.md`); homologação no ar em ECS Fargate. Pendente: JWE, do segundo MVP  
> **Stack Principal:** Java 25, Spring Boot 4.2.x, Springdoc OpenAPI / Swagger UI, PostgreSQL (write side), MongoDB (read side), RabbitMQ, Redis, React, AWS (ECS Fargate na homologação; EKS no desenho de produção)
> **Objetivo:** Fonte única da verdade (`spec.md` / `constitution`) para a especificação e implementação do Sistema de Controle de Fluxo de Caixa Diário.

---

## 1. Visão Geral e Objetivos de Negócio

Um comerciante precisa controlar seu fluxo de caixa diário registrando entradas (**créditos**) e saídas (**débitos**), além de consultar um relatório confiável com o **saldo diário consolidado**.

### 1.1 Objetivos de Negócio
* **Confiabilidade Operacional:** Garantir que o registro de vendas e despesas no PDV/aplicação (`core-api`) nunca pare por instabilidades na camada de relatórios ou consolidação.
* **Integridade Contábil:** Preservar histórico imutável de todos os lançamentos e estornos.
* **Agilidade Gerencial:** Oferecer saldo consolidado e visões por categoria/meio de pagamento em baixa latência, mesmo em dias de pico.

### 1.2 Perfis de Usuário
* **Operador:** cadastra categorias e faz lançamentos; vê os próprios lançamentos recentes, sem saldo nem relatórios.
* **Gerente:** faz tudo o que o Operador faz e também estorna, acessa relatórios, exporta e gere os usuários da própria empresa (RF-007).
* Comerciantes e meios de pagamento vêm pré-configurados no MVP.
* "Cadastrar" significa cadastrar categorias e lançamentos, para os dois perfis.
* O estorno é exclusivo do Gerente.

### 1.3 Organização do Repositório
* `infra/`: `docker-compose.yml`, manifestos em `infra/k8s/`, Terraform e definições do ECS em `infra/ecs/`, configuração de mensageria, scripts k6 em `infra/k6/`.
* `backend/`: projeto Maven multi-módulo com os 4 workloads Java.
* `frontend/`: interface web com 5 telas (entrada, novo lançamento, lançamentos recentes, relatórios e usuários). Stack: React + TypeScript + Vite.

### 1.4 Escopo: MVP vs. Arquitetura Alvo
| Escopo | O que entra |
| :--- | :--- |
| **MVP (Ambiente Local)** | Os 4 workloads em Java (`core-api`, `producer-outbox-relay`, `consumer-consolidation-data`, `reports-api`), interface web (`frontend/`), `docker-compose.yml` (PostgreSQL, MongoDB, RabbitMQ, Redis, MinIO), migrations Flyway, **Swagger/OpenAPI 3 + Swagger UI** com geração automática de `swagger.yaml` via Maven, **suíte completa de testes automatizados** (unitários, integração com Testcontainers e carga k6), manifestos Kubernetes (`Deployment`, `Service`, `Ingress`, `ConfigMap`, `Secret`, `HPA`) e documentação arquitetural completa no `README.md`. |
| **Homologação (AWS, no ar)** | As cinco aplicações e os serviços de apoio (PostgreSQL, MongoDB, RabbitMQ, Redis e Keycloak) em ECS Fargate, exportações no S3, ALB com WAF e observabilidade com coletor OpenTelemetry, CloudWatch e X-Ray. Detalhes em `infra/ecs/README.md` e `docs/observabilidade.md`. |
| **Arquitetura Alvo (AWS / Evolução)** | Provisionamento real em Amazon EKS, RDS PostgreSQL Multi-AZ como write side, MongoDB gerenciado como read side, Amazon MQ (RabbitMQ), ElastiCache (Redis), S3 para exportações, AWS Cognito/ALB/WAF e trilha OLAP futura para histórico > 1 ano. |

---

## 2. Mapa de Domínios e Capacidades

### 2.1 Domínios (DDD)
* **Core Domain — Lançamentos Financeiros (Write Side):** `core-api` + `producer-outbox-relay`.
* **Core Domain — Consolidação Diária e Relatórios (Read Side / CQRS):** `consumer-consolidation-data` + MongoDB + `reports-api`.
* **Supporting Subdomain — Comerciante e Classificação:** Módulo interno na `core-api` (Merchant, Categorias, Meios de Pagamento).
* **Generic Subdomain — Identidade e Acesso (IAM):** Delegado a IdP externo via OAuth2/OIDC/JWT: Keycloak no ambiente local e na homologação; Cognito no desenho de produção.
* **Generic Subdomain — Observabilidade e Auditoria:** OpenTelemetry, logs JSON estruturados e métricas em formato Prometheus, enviadas ao CloudWatch na homologação.

### 2.2 Capacidades de Negócio e Técnicas
* **Core:** Gestão de Lançamentos (débito/crédito/estorno), Consolidação Diária Assíncrona, Geração e Exportação de Relatórios.
* **Suporte:** Gestão do Comerciante (timezone de corte), Plano de Contas (categorias e meios de pagamento).
* **Transversais:** Isolamento de Falhas (Outbox + RabbitMQ + DLQ), propagação de mudanças do write side ao read side via eventos do outbox, Escalabilidade de Leitura (MongoDB + Redis), Segurança (TLS, JWT, Rate Limit), Auditoria, Documentação Viva (OpenAPI/Swagger) e Telemetria.

---

## 3. Requisitos Funcionais (RF)

### RF-001 — Registro de Lançamento com Idempotência (`core-api`)
Permitir registrar lançamentos de **crédito** ou **débito** vinculados a um comerciante (tabela `empresa`), categoria e meio de pagamento.
* **Regras de Negócio:**
  * `RN-001`: `valor` deve ser estritamente maior que zero (`NUMERIC(15,2)`).
  * `RN-002`: Header `Idempotency-Key` (gravado em `chave_idempotencia`) é obrigatório e único por comerciante.
  * `RN-003`: A gravação na tabela `lancamento_caixa` e na tabela `outbox_event` ocorre na **mesma transação de banco**.
  * `RN-008`: A data do lançamento vai de hoje até 7 dias corridos atrás, no fuso do comerciante; data futura é recusada.
  * `RN-009`: A mesma `Idempotency-Key` com payload diferente é recusada (`409 Conflict`). A chave é verificada antes da data.
* **Critérios de Aceitação:**
  * **Given** um lançamento válido com `Idempotency-Key` inédita, **When** `POST /v1/transactions` é chamado, **Then** retorna `201 Created`, persiste a transação com status `LIQUIDADO` e cria o evento `TransactionRecorded` com status `PENDING` no outbox.
  * **Given** uma retentativa com a mesma `Idempotency-Key` e mesmo payload, **When** `POST /v1/transactions` é chamado novamente, **Then** retorna `200 OK` (ou `201`) com o registro original sem duplicar lançamento nem evento no outbox.

### RF-002 — Estorno Imutável de Lançamento (`core-api`)
Permitir estornar um lançamento sem `DELETE` físico.
* **Regras de Negócio:**
  * `RN-004`: Lançamentos nunca são deletados. O estorno cria um novo lançamento de tipo inverso (`ENTRADA` <-> `SAIDA`) com `estorno_de_id` preenchido e marca o original como `ESTORNADO`.
  * `RN-005`: Um lançamento já estornado (`ESTORNADO`) não pode ser estornado novamente (`409 Conflict`). Estorno é sempre total, exige motivo e não pode ser estornado.
* **Critérios de Aceitação:**
  * **Given** um lançamento `LIQUIDADO`, **When** `POST /v1/transactions/{id}/reverse` é chamado, **Then** retorna `201 Created` com o lançamento inverso, atualiza o original para `ESTORNADO` e grava `TransactionReversed` na `outbox_event`.
  * **Given** um lançamento ocorrido em D-1 estornado em D0, **When** processado, **Then** o `data_lancamento` do estorno segue o timezone do comerciante na data do estorno (registrando impacto no dia do estorno); o original continua somando em D-1.

### RF-003 — Publicação Assíncrona via Outbox (`producer-outbox-relay`)
Ler eventos `PENDING` em `outbox_event` e publicá-los no **RabbitMQ** com garantia *at-least-once*.

A variável `OUTBOX_TYPE` define como os eventos são descobertos; a publicação é a mesma nos dois modos. Usar `SCHEDULE`, salvo necessidade medida de publicação quase imediata; resultados, riscos e recomendações em `docs/decisoes/outbox-cdc.md`, e a especificação em `specs/002-outbox-cdc-schedule/`.

| `OUTBOX_TYPE` | Descoberta | Pré-requisitos |
| :--- | :--- | :--- |
| `SCHEDULE` (padrão) | Busca periódica a cada 1 s | Nenhum |
| `CDC` | Replicação lógica do PostgreSQL (`pgoutput`), com busca de segurança a cada 10 s | `wal_level=logical`, publicação `outbox_cdc` (migration `V5`) e usuário `outbox_cdc` |

* **Critérios de Aceitação:**
  * **Given** registros `PENDING` em `outbox_event`, **When** o relay os descobre, por busca periódica ou CDC, e os reserva (`SELECT ... FOR UPDATE SKIP LOCKED`), **Then** publica no exchange `cashflow.events` com `publisher confirms` e marca o registro como `PUBLISHED`.
  * **Given** indisponibilidade temporária do RabbitMQ, **When** a publicação falha, **Then** incrementa `retry_count` com backoff exponencial sem afetar a `core-api`.
  * **Given** `OUTBOX_TYPE=CDC`, **When** um lançamento é confirmado, **Then** 95% dos eventos são publicados em até 500 ms, e o serviço parado não faz o PostgreSQL acumular histórico.
  * **Given** eventos pendentes, **When** `OUTBOX_TYPE` muda e o serviço reinicia, **Then** todos são publicados. Valor inválido impede a inicialização.

### RF-004 — Consolidação Diária Assíncrona e Idempotente (`consumer-consolidation-data`)
Consumir os eventos de lançamento do RabbitMQ e atualizar idempotentemente as projeções de leitura no MongoDB.
* **Regras de Negócio:**
  * `RN-006`: Antes de atualizar o saldo, verificar o id do evento na coleção MongoDB `eventos_processados`. Se já tiver sido aplicado, confirmar a mensagem (`ack`) e ignorar a duplicata.
  * `RN-007`: O corte diário respeita o fuso horário do comerciante (padrão `America/Sao_Paulo`).
  * `RN-010`: O saldo inicial é zero e pode ficar negativo. Lançamento retroativo recalcula o dia e todos os seguintes, e dias encerrados alterados são sinalizados.
  * `RN-011`: 95% dos lançamentos aparecem no relatório em até 60 s. O relatório exibe "atualizado até HH:MM" e indica saldo incompleto quando houver pendência.
* **Critérios de Aceitação:**
  * **Given** um evento de lançamento publicado, **When** consumido pelo `consumer-consolidation-data`, **Then** grava o lançamento em `extrato_lancamentos` e atualiza `saldo_diario_consolidado` (entradas, saídas, fechamento, quantidade e totais por categoria e meio de pagamento), qualquer que seja a ordem de chegada.
  * **Given** um evento entregue mais de uma vez, **When** consumido, **Then** a projeção não muda e a duplicata é descartada.
  * **Given** indisponibilidade temporária do MongoDB, **When** a escrita da projeção falha, **Then** o consumidor não confirma a mensagem e tenta de novo com backoff, sem limite. Mensagens inválidas vão para a DLQ após 5 tentativas, com alerta.

### RF-005 — Consulta de Consolidado Diário e Filtros (`reports-api`)
Disponibilizar o Centro de Relatórios com leitura rápida apoiada por Redis.
* **Filtros Suportados:** `start_date`, `end_date` (limite síncrono de 90 dias), `type` (`ENTRADA`/`SAIDA`), `category_id`, `payment_method_id` e `group_by` (`DAY`/`WEEK`/`MONTH`). Com filtro por tipo, categoria ou meio de pagamento, exibir só os totais do recorte, sem saldo de abertura ou fechamento.
* **Critérios de Aceitação:**
  * **Given** consulta em `GET /v1/reports/daily-balance?start_date=2026-12-01&end_date=2026-12-29`, **When** existir cache quente no Redis, **Then** retorna `200 OK` diretamente do Redis com latência baixa.
  * **Given** cache miss, **When** consulta as coleções de projeção no MongoDB, **Then** popula o Redis com TTL de 10 s e retorna `200 OK`.

### RF-006 — Exportação Assíncrona de Relatórios (`reports-api`)
Permitir que o Gerente exporte o extrato detalhado em **CSV** ou **PDF** (XLSX fica para depois) sem bloquear requisições síncronas.
* **Critérios de Aceitação:**
  * **Given** requisição em `POST /v1/reports/export` com período e formato, **When** validada, **Then** retorna `202 Accepted` com `job_id` e URL de polling `GET /v1/reports/export/{job_id}`.
  * **Given** CSV concluído, **When** consultado o status do job, **Then** retorna `CONCLUIDA` com o caminho de download autenticado, válido por 15 min e restrito a Gerentes da mesma empresa.
  * **Given** PDF concluído, **When** um Gerente da mesma empresa pede o link, **Then** recebe uma URL pré-assinada que dispensa login e vence 15 min após a conclusão. Detalhes em `specs/005-exportacao-pdf/`.

### RF-007 — Gestão de Usuários (`core-api`)
Permitir que o Gerente cadastre Operadores e Gerentes, os desabilite e reabilite e gere nova senha provisória, sempre na própria empresa. Detalhes em `specs/006-gestao-usuarios/`.
* **Critérios de Aceitação:**
  * **Given** cadastro válido, **When** enviado por um Gerente, **Then** retorna `201` com uma senha provisória, exibida só uma vez, válida por 72 horas e trocada no primeiro acesso.
  * **Given** usuário desabilitado com sessão aberta, **When** passam 5 minutos, **Then** nenhuma operação dele é aceita, e os lançamentos já feitos não mudam.
  * **Given** o único Gerente ativo ou o próprio autor, **When** se tenta desabilitá-lo, **Then** retorna `409`.
  * **Given** provedor de identidade fora do ar, **When** se usa a gestão, **Then** retorna `503`, sem afetar o registro de lançamentos.

---

## 4. Requisitos Não-Funcionais (RNF)

| ID | Categoria | Requisito / Meta Mensurável |
| :--- | :--- | :--- |
| **RNF-001** | Resiliência e Isolamento | A `core-api` **não pode** ficar indisponível se `reports-api`, `consumer-consolidation-data` ou Redis caírem. |
| **RNF-002** | Performance / Throughput | `reports-api` deve suportar **50 req/s** em dias de pico com **perda <= 5%** e latência p95 < 150ms (com cache) / < 400ms (sem valor no cache) / até 500ms com o cache desativado (`CACHE_HABILITADO=false`). |
| **RNF-003** | Disponibilidade | Meta de disponibilidade: `core-api` 99,9% e `reports-api` 99,5%. |
| **RNF-004** | Segregação de Dados (CQRS) | Write side em banco relacional PostgreSQL e read side em MongoDB, com credenciais e permissões separadas por serviço. Mudanças confirmadas no write side chegam ao read side pelos eventos do outbox via RabbitMQ; `reports-api` não consulta o banco de escrita. |
| **RNF-005** | Segurança | OAuth2/OIDC com tokens JWT assinados no formato **JWS** (RS256), validados em toda chamada REST; criptografia das chamadas por **TLS 1.2+**, até o serviço; criptografia em repouso (PostgreSQL, MongoDB e S3), Rate Limiting no Ingress/WAF e validação de escopos (`transactions:write`, `reports:read`). |
| **RNF-006** | Observabilidade | Logs JSON estruturados com `correlation_id`, traces via OpenTelemetry, métricas Actuator/Prometheus (latência, taxa de erro, eventos `PENDING` no outbox, *queue lag* e tamanho da DLQ). |
| **RNF-007** | **Testes Automatizados (Obrigatório)** | Todo requisito funcional (`RF-001` a `RF-007`) e regra de negócio (`RN-001` a `RN-011`) deve possuir testes automatizados: **Unitários** (JUnit 5 + Mockito, cobertura mínima de 80% no domínio/casos de uso), **Integração** (Spring Boot Test + **Testcontainers** com PostgreSQL, MongoDB, RabbitMQ e Redis reais) e **Carga/Resiliência** (script **k6** validando 50 req/s e perda <= 5% na `reports-api`). |
| **RNF-008** | **Documentação de API (Swagger / OpenAPI 3)** | As APIs REST (`core-api` e `reports-api`) devem usar **Springdoc OpenAPI + Swagger UI** (`springdoc-openapi-starter-webmvc-ui`), conter **anotações de documentação completas** nas classes (Controllers, DTOs, parâmetros e respostas) e gerar/atualizar automaticamente o arquivo **`swagger.yaml`** via comando Maven (`springdoc-openapi-maven-plugin`). |
| **RNF-009** | Exposição de Dados | Corpo de requisição, valores e descrições fora dos logs; `Cache-Control: no-store` nas respostas financeiras; TLS também entre o balanceador e os serviços. |
| **RNF-010** | Criptografia de Mensagem (segundo MVP) | Corpo do `POST /v1/transactions` aceito em **JWE** (`RSA-OAEP-256` + `A256GCM`), como complemento ao TLS. Não se aplica aos demais endpoints. |
| **RNF-011** | Região de Implantação | **Toda** a infraestrutura na AWS **deve** ficar na região `us-east-2` (Ohio): rede, contêineres, bancos, mensageria, cache, arquivos, segredos e certificados. Nenhum recurso regional pode ser criado em outra região. |

---

## 5. Modelo de Dados, Mensageria e Contratos

### 5.1 PostgreSQL — Banco Relacional do Write Side
* **Owner:** `core-api` (comandos) e `producer-outbox-relay` (`outbox_event` e `controle_heartbeat`; lê `id`, `ativo` e `razao_social` de `empresa`; no modo CDC, também lê a publicação `outbox_cdc`, que contém só o `id`).
* **Tabelas do MVP** (nomes em português):
  * `empresa` (`id`, `razao_social`, `documento`, `fuso_horario`, `ativo`, `criado_em`)
  * `empresa_sequencia` (`empresa_id`, `ultima_sequencia`) — numeração contígua dos lançamentos
  * `categoria` (`id`, `empresa_id`, `nome`, `ativo`) — nome único por empresa
  * `meio_pagamento` (`id`, `codigo`, `descricao`) — carga fixa via migration
  * `lancamento_caixa` (`id`, `empresa_id`, `categoria_id`, `meio_pagamento_id`, `estorno_de_id`, `motivo_estorno`, `sequencia`, `tipo` `ENTRADA`/`SAIDA`, `status` `LIQUIDADO`/`ESTORNADO`, `valor` `NUMERIC(15,2)` > 0, `data_lancamento`, `descricao`, `chave_idempotencia`, `hash_requisicao`, `criado_em`, `criado_por`)
  * `outbox_event` (`id`, `empresa_id`, `sequencia`, `aggregate_type`, `aggregate_id`, `event_type`, `payload` JSONB, `correlation_id`, `traceparent`, `status` `PENDING`/`PUBLISHED`/`FAILED`, `retry_count`, `next_attempt_at`, `created_at`, `published_at`)
  * `controle_heartbeat` (`id`, `enviado_em`) — linha única; garante um heartbeat por ciclo entre as instâncias do relay
  * `log_auditoria` (`id`, `empresa_id`, `nome_entidade`, `entidade_id`, `acao`, `executado_por`, `executado_em`)
  * `senha_provisoria` (`id`, `usuario_id`, `empresa_id`, `motivo`, `gerada_por`, `gerada_em`, `expira_em`, `situacao`, `aviso_lido_em`) — validade e aviso de redefinição; nunca guarda a senha. Os usuários ficam só no provedor de identidade
* **Restrições de banco:** `UNIQUE (empresa_id, chave_idempotencia)` e `UNIQUE (estorno_de_id)`, que impede dois estornos do mesmo lançamento.
* O saldo consolidado **não** existe no PostgreSQL.
* **Evolução futura, fora do MVP:** contas, centros de custo, parceiros de negócio (`parceiro_negocio`), recorrência, lançamentos previstos, taxas, transferências, anexos, hierarquia de categorias e saldo inicial por conta.

### 5.2 MongoDB — Banco de Projeções do Read Side
* **Owner:** `consumer-consolidation-data` grava as projeções; `reports-api` as lê e grava somente `jobs_exportacao` e `auditoria_leitura`. Cada serviço tem credencial própria com privilégio mínimo.
* **Coleções:**
  * `saldo_diario_consolidado`: abertura, entradas, saídas e fechamento por empresa e dia.
  * `totais_diarios`: totais por empresa, dia, tipo, categoria e meio de pagamento; atende a filtros combinados.
  * `controle_consolidacao`: sequência contígua aplicada, último heartbeat, `atualizadoAte`, razão social e fuso por empresa.
  * `extrato_lancamentos`: lançamentos individuais, para exportação e identificação de retroativos.
  * `eventos_processados` (`_id` = id do evento no outbox, `tipoEvento`, `processadoEm`) — deduplicação, com TTL de 90 dias.
  * `jobs_exportacao` e `auditoria_leitura`: gravadas pela `reports-api`.
  * Campos e índices completos: `specs/001-fluxo-caixa-diario/data-model.md`.
* **Valores monetários:** `BigDecimal` no Java e `Decimal128` no MongoDB (`@Field(targetType = FieldType.DECIMAL128)`). `Double` e `Float` são proibidos.

> **Invariante obrigatória:** PostgreSQL é a fonte de verdade de escrita; MongoDB contém somente modelos de leitura e o controle das exportações. Não criar dependências referenciais entre os bancos. As projeções são atualizadas pelos eventos do outbox entregues via RabbitMQ, nunca por dual-write síncrono da `core-api`.

### 5.3 Sincronização das Projeções (Outbox -> RabbitMQ -> MongoDB)
* A `core-api` grava `lancamento_caixa` e `outbox_event` na mesma transação; o `producer-outbox-relay` publica no RabbitMQ; o `consumer-consolidation-data` aplica no MongoDB.
* **Evento desnormalizado:** o payload leva tudo o que a projeção precisa, sem consulta à `core-api` nem ao PostgreSQL: `eventId`, `eventType`, `correlationId`, `empresaId`, `fusoHorario`, `lancamentoId`, `estornoDeId`, `categoria` {`id`, `nome`}, `meioPagamento` {`codigo`, `descricao`}, `tipo`, `status`, `descricao`, `valor`, `dataLancamento`, `criadoEm`.
* **Atomicidade:** `eventos_processados`, `extrato_lancamentos` e `saldo_diario_consolidado` são gravados na mesma transação MongoDB, e o `ack` só é enviado após o commit. O MongoDB precisa ser replica set, inclusive localmente e nos testes.
* **Ordem não garantida:** com várias instâncias, eventos podem chegar fora de ordem. A aplicação deve ser comutativa (somas incrementais), e o estorno deve funcionar mesmo que chegue antes do original.
* **Deduplicação além do TTL:** a existência do lançamento em `extrato_lancamentos` também impede reaplicar um evento antigo.
* **Reconstrução:** as projeções devem poder ser refeitas a partir dos eventos do outbox, que não podem ser expurgados sem alternativa de reconstrução.
* **Atualidade do saldo:** cada lançamento recebe uma sequência contígua por empresa, e o relay envia um heartbeat periódico com a última sequência confirmada. Com isso a `reports-api` calcula "atualizado até" e "saldo incompleto" sem consultar o PostgreSQL.

### 5.4 Topologia RabbitMQ
* **Exchange principal:** `cashflow.events` (tipo: `topic`, `durable: true`)
* **Routing keys:** `transaction.recorded`, `transaction.reversed` e `consolidation.heartbeat` (controle, nunca altera saldo)
* **Fila de consolidação:** `consolidation.transactions.q`, com retry e backoff; mensagens irrecuperáveis vão para `consolidation.transactions.dlq`, com alerta e reprocessamento.
* Novos consumidores devem criar filas próprias, sem compartilhar a fila de consolidação.

### 5.5 Contratos REST Principais (Erros em RFC 7807 Problem Details)
* **`core-api`:**
  * `POST /v1/transactions` -> `201` / `400` / `409` / `422`
  * `POST /v1/transactions/{id}/reverse` -> `201` / `404` / `409`
  * `GET /v1/encryption-keys` -> `200` (segundo MVP, chave pública do JWE)
  * `GET /v1/transactions` (recentes) e `GET /v1/payment-methods` -> `200`
  * `GET /v1/categories` | `POST /v1/categories` -> `200` / `201`
  * `POST /v1/categories/{id}/deactivate` -> `204`
  * `GET /v1/users` | `POST /v1/users` -> `200` / `201` / `409` / `503`
  * `POST /v1/users/{userId}/disable` | `/enable` | `/temporary-password` -> `200` / `404` / `409` / `503`
  * `GET /v1/me/password-notice` | `DELETE /v1/me/password-notice` -> `200` / `204`
* **`reports-api`:**
  * `GET /v1/reports/daily-balance` -> `200`
  * `GET /v1/reports/by-category` -> `200`
  * `POST /v1/reports/export` -> `202 Accepted`
  * `GET /v1/reports/export/{jobId}` -> `200`
  * `GET /v1/reports/export/{jobId}/download` (CSV) -> `200` / `410`
  * `POST /v1/reports/export/{jobId}/download-link` (PDF) -> `200` / `409` / `410`

### 5.6 Documentação OpenAPI 3 / Swagger UI e Geração do `swagger.yaml`
* **Dependência Maven obrigatória (`core-api` e `reports-api`):**
  * `org.springdoc:springdoc-openapi-starter-webmvc-ui` 3.3.x (compatível com Spring Boot 4.2).
  * Endpoints expostos: `/swagger-ui.html` (interface interativa), `/v3/api-docs` (JSON) e `/v3/api-docs.yaml` (YAML).
* **Anotações obrigatórias nas classes Java:**
  * Classe de configuração `OpenApiConfig` com `@OpenAPIDefinition` (título, versão, descrição, contato e segurança Bearer JWT via `@SecurityScheme`).
  * Controllers com `@Tag`, `@Operation`, `@ApiResponses` / `@ApiResponse` (incluindo erros RFC 7807) e `@Parameter` para headers (`Idempotency-Key`) e query params.
  * DTOs (request/response) com `@Schema(description = "...", example = "...", requiredMode = ...)` em todos os campos.
* **Geração automática do arquivo `swagger.yaml` via Maven:**
  * Configurar o plugin **`org.springdoc:springdoc-openapi-maven-plugin`** (junto com o `spring-boot-maven-plugin` nas fases `pre-integration-test` / `post-integration-test`) apontando `apiDocsUrl` para `http://localhost:8080/v3/api-docs.yaml`, `outputFileName` para `swagger.yaml` e `outputDir` para `docs/openapi/{modulo}` (ou `target/` + cópia versionada em `docs/`).
  * Comando Maven documentado no `README.md` para atualizar os arquivos sempre que houver alteração nas anotações:
    * `mvn verify -Popenapi` (ou `mvn springdoc-openapi:generate`).

---

## 6. Arquitetura de Implantação (AWS + Kubernetes)

Esta seção descreve a arquitetura alvo de produção. A homologação, no ar desde 2026-12-31, usa ECS Fargate com os bancos em contêineres: `infra/ecs/README.md` e o diagrama `docs/diagrams/data/implantacao-homologacao.svg`.

### 6.1 Serviços Gerenciados na AWS

Todos na região `us-east-2` (RNF-011).

| Camada | Serviço AWS | Finalidade |
| :--- | :--- | :--- |
| Orquestração | Amazon EKS | Execução dos 4 workloads Java |
| Borda / TLS | AWS ALB + WAF + Route 53 | Roteamento Ingress, TLS e Rate Limit |
| Banco de Escrita | Amazon RDS PostgreSQL (Multi-AZ) | Fonte relacional da verdade para comandos e transações |
| Banco de Leitura | Amazon DocumentDB ou MongoDB Atlas | Projeções CQRS consultadas pela `reports-api` |
| Mensageria de Domínio | Amazon MQ for RabbitMQ | Entrega dos eventos do outbox ao consumidor de projeções e a outros interessados |
| Cache | Amazon ElastiCache (Redis) | Cache de consultas da `reports-api` |
| Armazenamento | Amazon S3 | Exportações assíncronas (CSV e PDF) |
| Segurança / Config | AWS Secrets Manager + Cognito | Credenciais, chaves e autenticação JWT |

### 6.2 Estratégia Kubernetes (por Workload)
Todos os workloads devem possuir manifestos declarativos em `infra/k8s/` com:
* **`Deployment`**, **`Service`** (`ClusterIP`), **`ConfigMap`**, **`Secret`** para os workloads; os bancos, o RabbitMQ e o Redis gerenciados são serviços externos.
* **`Ingress`** (expondo apenas o frontend, `core-api` em `/api/core` e `reports-api` em `/api/reports`; workers não são expostos)
* **Probes:** `startupProbe`, `readinessProbe` (`/actuator/health/readiness`) e `livenessProbe` (`/actuator/health/liveness`)
* **`HPA` e `PDB` (`PodDisruptionBudget`):**
  * `core-api`: min 2 / max 6 réplicas (CPU/RAM), `HikariCP max-pool-size: 10`
  * `producer-outbox-relay`: min 2 / max 5 réplicas, que dividem os eventos entre si; escalar pela quantidade de pendentes (`outbox_pendentes`, via KEDA), `HikariCP max-pool-size: 4`. No modo CDC, reservar no PostgreSQL um slot e um `wal_sender` por réplica, em dobro para atualizações graduais
  * `consumer-consolidation-data`: min 2 / max 6 réplicas (CPU ou tamanho da fila via KEDA), com pool de conexões MongoDB configurado.
  * `reports-api`: min 2 / max 10 réplicas (CPU 65%, foco nos **50 req/s**), com pool de conexões MongoDB configurado para que o pico de leitura não afete a `core-api`.

---

## 7. Segurança, Observabilidade e Arquitetura de Transição

* **Segurança:** JWS garante autoria e integridade do token; a confidencialidade vem do TLS, pois JWS não criptografa. `core-api` e `reports-api` validam assinatura, algoritmo, emissor, audiência e validade, e recusam tokens sem assinatura (`alg: none`). O token vale 4 minutos, para o bloqueio de um usuário ter efeito em até 5. A API administrativa do provedor é usada só pela `core-api`, por endereço interno. Além disso, princípio do menor privilégio com credenciais segregadas para PostgreSQL e MongoDB, sem secrets hardcoded no Git, container rodando como usuário `non-root`.
* **Observabilidade:** Propagação de `traceparent` / `correlation_id` em HTTP -> PostgreSQL/outbox -> RabbitMQ (header AMQP) -> `consumer-consolidation-data` -> MongoDB e logs JSON. Na homologação, um coletor OpenTelemetry (ADOT) envia métricas ao CloudWatch e rastros ao X-Ray, com alarmes e painéis: `docs/observabilidade.md`.
* **Arquitetura de Transição (Legado -> Alvo):** Caso exista um monolito legado, aplicar o padrão **Strangler Fig**: (1) direcionar novos lançamentos para a `core-api` via Ingress/API Gateway; (2) popular as projeções MongoDB com uma carga inicial consistente e, depois, pelos eventos do outbox; (3) migrar leituras para `reports-api` gradualmente; (4) descomissionar o legado. Detalhes e diagramas: seções "Sistema legado" e "Arquitetura de transição" do `README.md`.

---

## 8. Diretrizes para o Harness / Agentes de IA (`constitution.md`)

### Restrições Estritas (O que o agente NÃO deve fazer)
1. **NÃO** criar dependências referenciais entre PostgreSQL e MongoDB, nem consultar os dois bancos como se fossem um único modelo de dados.
2. **NÃO** fazer chamadas HTTP síncronas da `core-api` para a `reports-api`.
3. **NÃO** usar `DELETE` ou `UPDATE` de valor em `lancamento_caixa` (apenas mudança de `status` para `ESTORNADO`).
4. **NÃO** omitir `Idempotency-Key` ou a deduplicação de eventos em `eventos_processados` no MongoDB.
5. **NÃO** expor `producer-outbox-relay`, `consumer-consolidation-data`, bancos ou mensageria no `Ingress`.
6. **NÃO** considerar nenhuma tarefa ou PR como concluída (**Definition of Done**) sem **testes automatizados escritos, executados e passando** (`mvn test` / `mvn verify`). Todo bug corrigido exige um teste de regressão automatizado.
7. **NÃO** criar ou alterar endpoints REST sem atualizar as **anotações Swagger/OpenAPI** (`@Tag`, `@Operation`, `@ApiResponses`, `@Schema`) e **regenerar o `swagger.yaml`** via comando Maven.
8. **NÃO** usar dual-write síncrono da `core-api` para PostgreSQL e MongoDB, nem conectar `reports-api` ou `consumer-consolidation-data` ao PostgreSQL, nem `core-api` ou `producer-outbox-relay` ao MongoDB; as projeções são alimentadas somente pelos eventos do outbox via RabbitMQ.
9. **NÃO** usar `Double` ou `Float` para dinheiro; usar `BigDecimal` e `Decimal128`.

### Padrão de Testes Automatizados Obrigatório para o Agente
* **Testes Unitários (`*Test.java`):** JUnit 5 + Mockito validando regras de negócio (`RN-001` a `RN-011`), validações de payload e exceções de domínio.
* **Testes de Integração (`*IT.java`):** `@SpringBootTest` + **Testcontainers** validando:
  * Atomicidade `lancamento_caixa` + `outbox_event` e idempotência da `core-api`.
  * Publicação no RabbitMQ e retry/DLQ do `producer-outbox-relay`.
  * Consumo idempotente de eventos (duplicados e fora de ordem), DLQ e cálculo de saldo nas coleções MongoDB pelo `consumer-consolidation-data`.
  * Cache hit/miss no Redis, leitura das projeções MongoDB e contratos REST da `reports-api`.
* **Testes de Carga (`infra/k6/`):** Script `load-test-reports.js` simulando **50 req/s** na `reports-api` com threshold `http_req_failed: ['rate<=0.05']` (<= 5% de perda).

### Ordem Recomendada de Decomposição (`/speckit-plan` / `tasks.md`)
1. **Fase 1 (Fundação):** Pastas `infra/`, `backend/` e `frontend/` + estrutura multi-módulo Java/Maven + `docker-compose.yml` (PostgreSQL, MongoDB, RabbitMQ, Redis, MinIO) + migrations Flyway + configuração base do **Springdoc OpenAPI (`springdoc-openapi-maven-plugin`)**.
2. **Fase 2 (Write Side):** `core-api` (lançamentos, estorno, idempotência, outbox, anotações Swagger) + geração do `swagger.yaml` + testes unitários e de integração com Testcontainers.
3. **Fase 3 (Mensageria):** `producer-outbox-relay` + topologia RabbitMQ para eventos de domínio + testes de integração.
4. **Fase 4 (Read Side):** `consumer-consolidation-data` atualizando projeções MongoDB + `reports-api` (MongoDB + Redis + endpoints de relatório + stub/job de exportação + anotações Swagger) + geração do `swagger.yaml` + testes unitários e de integração.
5. **Fase 5 (Frontend):** as 5 telas em `frontend/`, com permissões por perfil validadas no backend.
6. **Fase 6 (Infra, Carga & Entrega):** Manifestos Kubernetes (`infra/k8s/`), teste de carga **k6** (validando **50 req/s** e perda <= 5%) e `README.md` final (incluindo o comando Maven para atualizar os arquivos `swagger.yaml`).
7. **Segundo MVP:** JWE no corpo do `POST /v1/transactions`.

---

## 9. Checklist de Validação e Pontos em Aberto (Blind Spots)
* [x] **Estorno em dia diferente:** o impacto entra na data do estorno (`D0`).
* [x] **Alcance de "cadastrar":** categorias e lançamentos, para os dois perfis.
* [x] **Estorno:** exclusivo do Gerente.
* [x] **Stack do `frontend/`:** React + TypeScript + Vite.
* [x] **Exportação local:** MinIO, compatível com S3, no `docker-compose.yml`.
* [x] **Java 25, Maven e Spring Boot 4.2.1.** A linha 3.x perdeu o suporte aberto em 2026-06-30.
* [x] **Estimativa de custos (FinOps):** `docs/decisoes/custos-aws.md`, com resumo no `README.md`.
* [x] **JWE:** adiado para o segundo MVP (decidido em 2026-12-31).