# Data Model: Controle de Fluxo de Caixa Diário

Decisões citadas como D1 a D12 estão em [research.md](./research.md). "Comerciante" na spec é `empresa` no banco.

Diagramas do MVP: [PostgreSQL](../../docs/diagrams/data/dados-postgres-mvp.svg) e [MongoDB](../../docs/diagrams/data/dados-mongodb-mvp.svg). Evolução, fora do MVP: [PostgreSQL](../../docs/diagrams/data/dados-postgres-final.svg) e [MongoDB](../../docs/diagrams/data/dados-mongodb-final.svg).

## PostgreSQL (escrita)

### empresa
`id` UUID PK · `razao_social` · `documento` único · `fuso_horario` padrão `America/Sao_Paulo` · `ativo` · `criado_em`

O fuso não muda após o primeiro lançamento.

### empresa_sequencia
`empresa_id` PK/FK · `ultima_sequencia` BIGINT, inicial 0. Incrementada na transação do lançamento (D1).

### categoria
`id` UUID PK · `empresa_id` FK · `nome` · `ativo`

- `UNIQUE (empresa_id, lower(nome))`. Sem exclusão nem renomeação (FR-025).

### meio_pagamento
`id` UUID PK · `codigo` único · `descricao`. Carga fixa: dinheiro, PIX, débito, crédito, boleto, transferência, outro.

### lancamento_caixa

| Campo | Tipo | Regra |
| :--- | :--- | :--- |
| `id` | UUID PK | |
| `empresa_id`, `categoria_id`, `meio_pagamento_id` | UUID FK | Obrigatórios; categoria ativa e da mesma empresa, exceto em estorno |
| `sequencia` | BIGINT | `UNIQUE (empresa_id, sequencia)` |
| `tipo` | texto | `ENTRADA` ou `SAIDA` |
| `status` | texto | `LIQUIDADO` ou `ESTORNADO` |
| `valor` | NUMERIC(15,2) | Maior que zero |
| `data_lancamento` | DATE | De hoje até 7 dias atrás, no fuso da empresa |
| `descricao` | texto | Opcional, até 200 caracteres |
| `estorno_de_id` | UUID FK | `UNIQUE`; nulo se não for estorno |
| `motivo_estorno` | texto | Obrigatório se, e somente se, houver `estorno_de_id` |
| `chave_idempotencia` | texto | `UNIQUE (empresa_id, chave_idempotencia)` |
| `hash_requisicao` | texto | Detecta a mesma chave com dados diferentes (D7) |
| `criado_em`, `criado_por` | | Obrigatórios |

**Estados**: `LIQUIDADO` → `ESTORNADO`, sem volta. Um estorno nunca é estornado. Trigger protege a imutabilidade (D10).

### outbox_event
`id` UUID PK · `empresa_id` · `sequencia` · `aggregate_type` · `aggregate_id` · `event_type` · `payload` JSONB · `correlation_id` · `traceparent` · `status` · `retry_count` · `next_attempt_at` · `created_at` · `published_at`

- **Estados**: `PENDING` → `PUBLISHED`. O relay não desiste; `FAILED` fica reservado a evento que nunca poderá ser publicado, como tipo desconhecido; exige correção manual.
- Índices: (`status`, `next_attempt_at`) e (`empresa_id`, `sequencia` DESC). Sem expurgo no MVP, para permitir a reconstrução.

### controle_heartbeat
`id` (sempre 1) · `enviado_em`. Linha única que faz só uma instância do relay enviar o heartbeat em cada ciclo.

### senha_provisoria
Validade e aviso da senha provisória, nunca a senha. Campos e regras na [spec 006](../006-gestao-usuarios/data-model.md).

### log_auditoria
`id` · `empresa_id` · `nome_entidade` · `entidade_id` · `acao` · `executado_por` · `executado_em`. Somente inserção. Registra lançamentos, estornos, categorias, gestão de usuários e acessos negados da `core-api`.

### Permissões
- `core-api`: leitura e inserção; `UPDATE` só em `lancamento_caixa.status`, `categoria.ativo` e `empresa_sequencia`.
- `producer-outbox-relay`: leitura e atualização em `outbox_event`; leitura de `empresa` (`id`, `ativo`, `razao_social`); leitura e atualização em `controle_heartbeat`.
- `outbox_cdc` (só com `OUTBOX_TYPE=CDC`): replicação lógica, sem acesso às tabelas. A publicação `outbox_cdc` contém só o `id` das inclusões em `outbox_event`.

## MongoDB (leitura)

Replica set obrigatório. Valores em `Decimal128`.

| Coleção | `_id` | Campos | Índices |
| :--- | :--- | :--- | :--- |
| `controle_consolidacao` | `empresaId` | `sequenciaContigua`, `sequenciasAdiantadas[]`, `ultimoHeartbeat` {`sequencia`, `capturadoEm`}, `atualizadoAte`, `razaoSocial`, `fusoHorario`, `versao` | |
| `saldo_diario_consolidado` | `empresaId#data` | `empresaId`, `dataReferencia`, `saldoAbertura`, `totalEntradas`, `totalSaidas`, `saldoFechamento`, `quantidadeLancamentos` | único (`empresaId`, `dataReferencia`) |
| `totais_diarios` | `empresaId#data#tipo#categoriaId#meio` | dimensões, `categoriaNome`, `total`, `quantidade` | (`empresaId`, `dataReferencia`) |
| `extrato_lancamentos` | id do lançamento | `empresaId`, `sequencia`, `categoria`, `meioPagamento`, `tipo`, `status`, `descricao`, `valor`, `dataLancamento`, `dataRegistro`, `retroativo`, `estornoDeId`, `criadoEm`, `criadoPor` | (`empresaId`, `dataLancamento`, `sequencia`); (`empresaId`, `retroativo`, `dataLancamento`); `estornoDeId` |
| `eventos_processados` | id do evento | `tipoEvento`, `processadoEm` | TTL de 90 dias |
| `jobs_exportacao` | UUID | `empresaId`, `solicitadoPor`, `formato`, `status`, `filtros` {`inicio`, `fim`, `tipo`, `categoriaId`, `meioPagamento`}, `chaveArquivo`, `atualizadoAte`, `posseAte`, `tentativas`, `criadoEm`, `concluidoEm`, `expiraEm` | (`status`, `posseAte`) |
| `auditoria_leitura` | UUID | `empresaId`, `usuario`, `acao`, `ocorridoEm` | (`empresaId`, `ocorridoEm`) |

**Invariantes**
- `saldoFechamento = saldoAbertura + totalEntradas - totalSaidas`.
- A abertura de um dia é o fechamento do dia anterior com movimento, ou zero.
- Dia sem documento repete o último fechamento, com totais zerados.
- A soma de `totais_diarios` de um dia é igual aos totais de `saldo_diario_consolidado`.

**Estados da exportação**: `PENDENTE` → `PROCESSANDO` → `CONCLUIDA` → `EXPIRADA`, ou `PROCESSANDO` → `FALHOU`. O prazo de 15 min conta de `concluidoEm`.

**Permissões**: `consumer-consolidation-data` escreve nas cinco primeiras; a `reports-api` as lê e escreve só em `jobs_exportacao` e `auditoria_leitura`.
