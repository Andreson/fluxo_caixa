# Runbooks de Observabilidade — Fluxo de Caixa (`us-east-2`)

Guia rápido de resposta a incidentes para os alarmes do módulo `infra/ecs/observabilidade/`.

> **Regra PRD §8:** Nunca cole valores financeiros, descrições de lançamentos, corpos de requisição ou query strings de filtros em tickets, chats ou logs manuais. Use apenas `trace_id`, `correlation_id`, `service.name`, `error.type` e IDs técnicos.

---

<a id="p1-apis-indisponiveis"></a>
## P1 — APIs indisponíveis

- **Impacto:** `core-api` ou `reports-api` sem tarefas em execução ou com taxa de erro HTTP 5xx acima do SLO.
- **Diagnóstico rápido:**
  1. Abra o dashboard `*-01-executivo-slos` para identificar qual serviço disparou.
  2. Verifique o alarme filho em estado `ALARM` (`*-sem-tarefas` ou `*-erro-5xx`).
  3. Siga o runbook específico: [#ecs-sem-tarefas](#ecs-sem-tarefas) ou [#api-erro-5xx](#api-erro-5xx).
- **Mitigação:** Restaurar tarefas ECS ou reverter o último deploy se a falha começou após rollout.
- **Critério de resolução:** Composite Alarm retorna a `OK` com `RunningTaskCount >= 1` e taxa 5xx abaixo do limiar por 3 minutos consecutivos.

---

<a id="p1-pipeline-cqrs-degradado"></a>
## P1 — Pipeline CQRS degradado

- **Impacto:** Atraso ou perda de propagação entre escrita (`core-api`/PostgreSQL) e leitura (`reports-api`/DocumentDB).
- **Diagnóstico rápido:**
  1. Abra o dashboard `*-02-pipeline-cqrs-e-dados`.
  2. Identifique qual alarme filho entrou em `ALARM`: outbox, CDC WAL, DLQ ou atraso de consolidação.
  3. Siga a seção correspondente abaixo.
- **Mitigação:** Normalizar `producer-outbox-relay`, `consumer-consolidation-data`, RabbitMQ ou DocumentDB conforme a causa raiz.
- **Critério de resolução:** Todos os alarmes filhos retornam a `OK` e os saldos voltam a atualizar dentro do SLO (< 30 s).

---

<a id="api-erro-5xx"></a>
## API / Borda — Taxa de erro HTTP 5xx

- **Impacto:** Requisições de clientes falhando no `core-api`, `reports-api`, API Gateway ou ALB.
- **Diagnóstico rápido:**
  1. Rode a consulta salva `02-erros-recentes-por-servico` no Logs Insights.
  2. No AWS X-Ray (`us-east-2`), filtre traces com `fault = true` e capture o `trace_id`.
  3. Execute `01-rastrear-por-trace-id` com o `trace_id` para ver a cadeia completa sem expor payloads.
  4. Confira o dashboard `*-02-pipeline-cqrs-e-dados` para descartar indisponibilidade de PostgreSQL, DocumentDB ou IdP/Cognito.
- **Mitigação:** Se correlacionado com deploy recente, faça rollback da task definition; se for dependência indisponível, verifique security groups, segredos e limites de conexão.
- **Critério de resolução:** Taxa de erro 5xx abaixo de `1%` (e `<= 5` erros/min no ALB) por 3 janelas consecutivas de 1 minuto.

---

<a id="api-latencia-alta"></a>
## API — Latência média alta

- **Impacto:** Experiência degradada na gravação ou consulta de relatórios.
- **Diagnóstico rápido:**
  1. Abra o X-Ray e ordene traces pelo maior tempo de resposta (`responseTime`).
  2. Verifique saturação de CPU/memória no dashboard `*-03-infraestrutura-ecs-e-adot`.
  3. Confira `hikaricp_connections_pending` (se for `core-api`) e `relatorio_cache_total` / Redis (se for `reports-api`).
- **Mitigação:** Ajustar `desiredCount` / autoscaling do serviço, investigar queries lentas no banco ou restaurar o cache Redis se a taxa de miss disparar.
- **Critério de resolução:** Latência média abaixo do limiar configurado (`0,5s` core-api / `1,0s` reports-api) por 5 minutos.

---

<a id="ecs-sem-tarefas"></a>
## ECS — Serviço sem tarefas em execução

- **Impacto:** Indisponibilidade total do serviço afetado (ou perda de coleta de métricas/traces se for `adot-collector`).
- **Diagnóstico rápido:**
  1. Verifique os eventos do serviço no ECS (`aws ecs describe-services --region us-east-2`).
  2. Inspecione o log group `/ecs/<prefixo>/<servico>` em busca de erro de startup, variável obrigatória ausente, falha de certificado ou `OutOfMemory`.
  3. Confirme saúde das dependências (RDS, DocumentDB, Amazon MQ, SSM no caso do ADOT).
- **Mitigação:** Corrigir configuração/segredo, reverter task definition anterior ou aumentar limite de memória se houver `OOMKilled`.
- **Critério de resolução:** `RunningTaskCount >= 1` estável por 2 minutos consecutivos e alarme retorna a `OK`.

---

<a id="ecs-saturacao"></a>
## ECS — Saturação de CPU ou memória

- **Impacto:** Risco de throttling, pausas longas de GC ou reinício por OOM.
- **Diagnóstico rápido:**
  1. No dashboard `*-03-infraestrutura-ecs-e-adot`, compare `CpuUtilized`/`CpuReserved`, `MemoryUtilized`/`MemoryReserved` e `jvm_memory_used_bytes` (`area=heap`) com `jvm_gc_pause_seconds_max`.
  2. Verifique se houve aumento súbito de tráfego ou loop de retentativas no `producer-outbox-relay`/`consumer-consolidation-data`.
- **Mitigação:** Escalar horizontalmente ou revisar alocação de CPU/memória/heap na task definition.
- **Critério de resolução:** CPU e memória abaixo de `85%` por 5 minutos consecutivos.

---

<a id="outbox-falhos"></a>
## Outbox — Eventos com status `FAILED`

- **Impacto:** Eventos com `event_type` desconhecido ou inválido foram isolados e não são publicados, deixando o relatório incompleto.
- **Diagnóstico rápido:**
  1. Execute a consulta salva `03-falhas-pipeline-cqrs-outbox-dlq` no Logs Insights.
  2. Verifique `core-api` e `producer-outbox-relay` para compatibilidade de versão do contrato `event-contracts`.
- **Mitigação:** Corrigir a versão do relay/contrato se for incompatibilidade de schema; após correção, reprocessar os IDs `FAILED` voltando status para `PENDING` via procedimento controlado.
- **Critério de resolução:** `outbox_falhos = 0`.

---

<a id="outbox-espera-alta"></a>
## Outbox — Espera alta ou fila de pendentes acumulada

- **Impacto:** Atraso na publicação de eventos do PostgreSQL para o RabbitMQ.
- **Diagnóstico rápido:**
  1. Verifique se `producer-outbox-relay` está saudável e em qual modo opera (`outbox_modo`: `CDC` ou `SCHEDULE`).
  2. Execute `03-falhas-pipeline-cqrs-outbox-dlq` buscando indisponibilidade de RabbitMQ ou lock/lentidão no PostgreSQL.
  3. Confira `outbox_retentativas_total` e `outbox_lote_duracao_seconds_max` no dashboard `*-02-pipeline-cqrs-e-dados`.
- **Mitigação:** Restaurar conectividade/capacidade do Amazon MQ RabbitMQ ou escalar o `producer-outbox-relay`.
- **Critério de resolução:** `outbox_espera_seconds <= 30` e `outbox_pendentes` dentro do patamar normal por 5 minutos.

---

<a id="outbox-cdc-wal-retido"></a>
## Outbox CDC — WAL retido elevado no PostgreSQL

- **Impacto:** Risco de o slot de replicação lógica preencher o limite (`max_slot_wal_keep_size = 1024 MB`) ou degradar espaço em disco no RDS.
- **Diagnóstico rápido:**
  1. Confira `outbox_cdc_atraso_bytes` e `outbox_cdc_retido_bytes` no dashboard `*-02-pipeline-cqrs-e-dados`, e `OldestReplicationSlotLag` no RDS.
  2. Verifique se o `producer-outbox-relay` está travado ou com erro de conexão de replicação.
- **Mitigação:** Reiniciar ou escalar a task do `producer-outbox-relay`; em caso extremo de slot órfão, remover o slot inativo seguindo o procedimento de banco.
- **Critério de resolução:** `outbox_cdc_retido_bytes` abaixo de 512 MB e em tendência de queda.

---

<a id="consolidacao-dlq"></a>
## Consolidação — Mensagens enviadas à DLQ

- **Impacto:** Lançamentos falharam após 5 tentativas e não foram consolidados no DocumentDB.
- **Diagnóstico rápido:**
  1. Execute `03-falhas-pipeline-cqrs-outbox-dlq` procurando `Mensagem enviada à DLQ` e `error.type` (sem expor corpo financeiro).
  2. Rastreie o `trace_id` ou `correlation_id` usando `01-rastrear-por-trace-id`.
- **Mitigação:** Corrigir a causa raiz (bug, schema ou versão); reprocessar a fila DLQ apenas após validar idempotência do consumidor.
- **Critério de resolução:** Nenhum novo incremento em `consolidacao_dlq_total` e DLQ drenada/tratada.

---

<a id="consolidacao-atraso-alto"></a>
## Consolidação — Atraso acima do SLO

- **Impacto:** Saldos e relatórios consolidados defasados em relação aos lançamentos registrados.
- **Diagnóstico rápido:**
  1. No dashboard `*-02-pipeline-cqrs-e-dados`, compare `consolidacao_atraso_seconds_max`, `consolidacao_duracao_seconds_max`, `MessageReadyCount` e `ConsumerCount` no RabbitMQ.
  2. Verifique `consolidacao_retentativas_total` (`banco_indisponivel` indica instabilidade no DocumentDB).
- **Mitigação:** Verificar saúde/CPU do DocumentDB ou escalar `consumer-consolidation-data`.
- **Critério de resolução:** `consolidacao_atraso_seconds_max <= 30s` por 3 minutos consecutivos.

---

<a id="hikari-pendente"></a>
## HikariCP — Threads aguardando conexão

- **Impacto:** Gargalo iminente no acesso ao PostgreSQL (`core-api` ou `producer-outbox-relay`).
- **Diagnóstico rápido:**
  1. Confira `hikaricp_connections_active`, `pending` e `max` no dashboard `*-03-infraestrutura-ecs-e-adot`.
  2. Correlacione com `CPUUtilization` e `DatabaseConnections` do RDS PostgreSQL.
- **Mitigação:** Identificar transações longas/locks no PostgreSQL; revisar `maximum-pool-size` apenas se houver folga de conexões no RDS.
- **Critério de resolução:** `hikaricp_connections_pending = 0` por 5 minutos.

---

<a id="exportacoes-falhas"></a>
## Relatórios — Exportações abandonadas

- **Impacto:** Usuários não receberam arquivos CSV/PDF após 3 tentativas de geração.
- **Diagnóstico rápido:**
  1. Rode a consulta salva `04-exportacoes-falhas-e-cache-reports` no Logs Insights.
  2. Verifique permissões/conectividade do bucket S3 de exportações e carga no DocumentDB.
- **Mitigação:** Corrigir falha de armazenamento, timeout ou memória; orientar reenvio da solicitação se necessário.
- **Critério de resolução:** Sem novos eventos com `resultado = abandonada` em `exportacoes_processadas_total`.

---

<a id="logs-erros-pico"></a>
## Logs — Pico de registros `ERROR`

- **Impacto:** Possível regressão, falha silenciosa ou instabilidade de dependência mesmo antes de estourar o alarme de 5xx.
- **Diagnóstico rápido:**
  1. Execute `02-erros-recentes-por-servico` no Logs Insights para agrupar por `service.name`, `log.logger` e `error.type`.
  2. Pegue um `trace_id` de amostra e rode `01-rastrear-por-trace-id`.
- **Mitigação:** Tratar conforme a exceção e serviço identificado (dependência externa, configuração ou bug).
- **Critério de resolução:** Taxa de `ERROR` retorna para `< 10` em 5 minutos.

---

<a id="adot-saude"></a>
## ADOT Collector — Erros ou perda de telemetria

- **Impacto:** Lacunas nas métricas CloudWatch (`FluxoCaixa/Aplicacao`) ou nos traces X-Ray (não afeta o tráfego de negócio diretamente).
- **Diagnóstico rápido:**
  1. Execute a consulta salva `05-saude-adot-collector` no Logs Insights.
  2. Verifique CPU/memória do serviço `adot-collector` no dashboard `*-03-infraestrutura-ecs-e-adot`.
  3. Confirme acesso HTTPS via NAT para CloudWatch Logs EMF e X-Ray, além da validade do parâmetro SSM `adot-config`.
- **Mitigação:** Ajustar `limit_mib`/memória da tarefa ADOT ou reiniciar o serviço caso o `ecs_observer` ou exporter tenha travado.
- **Critério de resolução:** `adot_collector_erros < 5` em 5 minutos e métricas atualizadas no namespace `FluxoCaixa/Aplicacao`.

---

<a id="dados-postgres"></a>
## Dados — RDS PostgreSQL (CPU ou espaço em disco)

- **Impacto:** Degradação na gravação de lançamentos (`core-api`) e no outbox/CDC (`producer-outbox-relay`).
- **Diagnóstico rápido:**
  1. Verifique `CPUUtilization`, `FreeStorageSpace`, `DatabaseConnections` e `OldestReplicationSlotLag` no dashboard `*-02-pipeline-cqrs-e-dados`.
  2. Se espaço em disco caiu rápido, confira [#outbox-cdc-wal-retido](#outbox-cdc-wal-retido).
- **Mitigação:** Liberar retenção de WAL/slots órfãos, otimizar queries ou escalar armazenamento/classe do RDS.
- **Critério de resolução:** CPU `< 80%` e `FreeStorageSpace` acima de 5 GB.

---

<a id="dados-documentdb"></a>
## Dados — DocumentDB (CPU alta)

- **Impacto:** Lentidão em consultas de relatórios e atraso na consolidação.
- **Diagnóstico rápido:**
  1. Confira `CPUUtilization`, `DatabaseConnections` e `BufferCacheHitRatio` no dashboard `*-02-pipeline-cqrs-e-dados`.
  2. Verifique se houve queda no hit rate do cache Redis (dashboard `*-01-executivo-slos`).
- **Mitigação:** Restaurar cache Redis, revisar índices/consultas pesadas ou adicionar réplica/escalar instância DocumentDB.
- **Critério de resolução:** CPU `< 80%` por 5 minutos.

---

<a id="dados-rabbitmq"></a>
## Dados — Amazon MQ RabbitMQ (fila ou memória)

- **Impacto:** Backpressure no pipeline assíncrono; memória alta pode bloquear publishers no broker.
- **Diagnóstico rápido:**
  1. Confira `MessageReadyCount`, `MessageUnacknowledgedCount`, `ConsumerCount`, `RabbitMQMemUsed` e `RabbitMQMemLimit`.
  2. Verifique se `consumer-consolidation-data` está ativo e saudável.
- **Mitigação:** Escalar `consumer-consolidation-data`, normalizar o DocumentDB (que faz o consumer devolver mensagens) ou escalar a classe do broker.
- **Critério de resolução:** Memória `< 80%` e `MessageReadyCount <= 1000`.

---

<a id="dados-redis"></a>
## Dados — ElastiCache Redis (memória alta)

- **Impacto:** Evictions ou erros de cache em `reports-api`, elevando carga no DocumentDB.
- **Diagnóstico rápido:**
  1. Confira `DatabaseMemoryUsagePercentage`, `CacheHits` e `CacheMisses` no dashboard `*-02-pipeline-cqrs-e-dados`.
  2. Note que `reports-api` degrada graciosamente quando o cache falha (ver `relatorio_cache_total`).
- **Mitigação:** Avaliar TTL das chaves, política de eviction ou escalar o nó Redis.
- **Critério de resolução:** `DatabaseMemoryUsagePercentage < 85%` por 5 minutos.
