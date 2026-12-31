# Observabilidade e Monitoramento — Arquitetura, Decisões e Guia de Implantação

Documentação consolidada da arquitetura de observabilidade, das decisões técnicas adotadas, dos **5 passos de implementação** e do **passo a passo completo de implantação, validação e operação** do Sistema de Controle de Fluxo de Caixa Diário.

Documentos relacionados:
- [Runbooks de Observabilidade](runbooks/observabilidade.md) — 19 procedimentos de resposta a incidentes vinculados aos alarmes.
- [Módulo Terraform de Observabilidade](../infra/ecs/observabilidade/README.md) — referência do módulo `infra/ecs/observabilidade/`.
- [Provisionamento via GitHub Actions](terraform-actions.md) — regras gerais dos workflows Terraform com state no S3 e trava de plano.
- [Deploy no ECS](../infra/ecs/GITHUB.md) — ordem de deploy dos contêineres e segredos do ambiente `aws`.
- [Alertas Prometheus](../infra/observabilidade/alertas.yml) — regras para ambiente local e Kubernetes.

## Sumário

- [1. Visão Geral e Princípios](#1-visão-geral-e-princípios)
- [2. Decisões Arquiteturais de Observabilidade](#2-decisões-arquiteturais-de-observabilidade)
- [3. Detalhamento dos 5 Passos Decididos e Implantados](#3-detalhamento-dos-5-passos-decididos-e-implantados)
  - [Passo 1 — Coleta de Métricas com ADOT Collector (`Prometheus → CloudWatch EMF`)](#passo-1--coleta-de-métricas-com-adot-collector-prometheus--cloudwatch-emf)
  - [Passo 2 — Rastreamento Distribuído OpenTelemetry (`OTLP → AWS X-Ray`)](#passo-2--rastreamento-distribuído-opentelemetry-otlp--aws-x-ray)
  - [Passo 3 — Alarmes CloudWatch (SLOs, Pipeline CQRS, Saturação, Dados e Borda)](#passo-3--alarmes-cloudwatch-slos-pipeline-cqrs-saturação-dados-e-borda)
  - [Passo 4 — Notificações SNS Seguras e Runbooks Operacionais](#passo-4--notificações-sns-seguras-e-runbooks-operacionais)
  - [Passo 5 — Logs Estruturados, Metric Filters, Logs Insights e Dashboards](#passo-5--logs-estruturados-metric-filters-logs-insights-e-dashboards)
- [4. Passo a Passo Completo para Implantar Observabilidade e Monitoramento](#4-passo-a-passo-completo-para-implantar-observabilidade-e-monitoramento)
- [5. Catálogo Completo de Métricas Curadas](#5-catálogo-completo-de-métricas-curadas)
- [6. Monitoramento Local, Kubernetes e Auditoria de Logs](#6-monitoramento-local-kubernetes-e-auditoria-de-logs)
- [7. Suíte de Testes Automatizados e Diagnóstico Rápido](#7-suíte-de-testes-automatizados-e-diagnóstico-rápido)
- [8. Mapa de Arquivos no Repositório](#8-mapa-de-arquivos-no-repositório)

---

## 1. Visão Geral e Princípios

A observabilidade atende diretamente ao **Princípio VII** da [Constituição](../.specify/memory/constitution.md) (*Contratos Documentados e Operação Observável*), aos requisitos não-funcionais do [PRD.md](../PRD.md) (**RNF-006** observabilidade, **RNF-009** sigilo de dados financeiros, **RNF-011** região `us-east-2` e **§8** restrições obrigatórias) e ao SLO **NFR-004** (95% dos lançamentos consolidados em até 60 s).

### Arquitetura de Ponta a Ponta na AWS (`us-east-2`)

```mermaid
flowchart LR
    subgraph APPS["Aplicacoes Java no ECS Fargate"]
        CORE["core-api (:9081)"]
        RELAY["producer-outbox-relay (:9082)"]
        CONS["consumer-consolidation-data (:9083)"]
        REP["reports-api (:9084)"]
    end

    subgraph OBS["Coleta Centralizada (Fargate ARM64)"]
        ADOT["ADOT Collector (ecs_observer + Prometheus + OTLP)"]
        SAN["Processador attributes/sanitizar_prd8"]
    end

    subgraph CW["AWS CloudWatch e X-Ray (us-east-2)"]
        LOGS["CloudWatch Log Groups (/ecs/<prefixo>/<app>)"]
        EMF["Log Group EMF (.../prometheus)"]
        MET["CloudWatch Metrics (FluxoCaixa/Aplicacao)"]
        MF["Metric Filters (FluxoCaixa/Aplicacao/Logs)"]
        LI["Logs Insights (5 consultas salvas)"]
        XRAY["AWS X-Ray (Traces)"]
        ALM["Metric Alarms + 2 Composite Alarms P1"]
        DASH["3 CloudWatch Dashboards"]
    end

    subgraph RESP["Notificacao e Operacao"]
        SNS_C["SNS alertas-criticos (P1)"]
        SNS_A["SNS alertas-aviso (P2)"]
        DEST["E-mail / Webhook HTTPS"]
        RB["Runbooks (docs/runbooks/observabilidade.md)"]
    end

    APPS -->|"Logs JSON ECS"| LOGS
    ADOT -->|"Scrape /actuator/prometheus"| APPS
    APPS -->|"OTLP gRPC :4317"| SAN
    SAN --> XRAY
    ADOT -->|"awsemf (NoDimensionRollup)"| EMF
    EMF --> MET
    LOGS --> MF
    LOGS --> LI
    MF --> ALM
    MET --> ALM
    MET --> DASH
    LOGS --> DASH
    ALM --> SNS_C
    ALM --> SNS_A
    SNS_C --> DEST
    SNS_A --> DEST
    ALM -.->|"Ancora no alarme"| RB
```

---

## 2. Decisões Arquiteturais de Observabilidade

| # | Decisão | Justificativa Técnica | Onde é Garantida |
| :-: | :--- | :--- | :--- |
| **1** | **Modelo 100% AWS Nativo (CloudWatch + AWS X-Ray)** | Elimina a operação de clusters próprios de Prometheus, Grafana, Loki ou Jaeger na AWS, reduzindo custo operacional e mantendo integração nativa com ECS, RDS, DocumentDB, Amazon MQ, ElastiCache, API Gateway e ALB. Os endpoints `/actuator/prometheus` continuam disponíveis para uso local/Kubernetes. | [infra/ecs/observabilidade/README.md](../infra/ecs/observabilidade/README.md) |
| **2** | **Região única `us-east-2` (Ohio)** | Cumpre `RNF-011`: coletor, logs, métricas EMF, X-Ray, SNS, SSM, Cloud Map, alarmes e dashboards residem obrigatoriamente em `us-east-2`. | `precondition` em [adot.tf](../infra/ecs/observabilidade/adot.tf#L41-L46) e testes Terraform |
| **3** | **Portas de gestão internas e Security Groups sem CIDR** | `/actuator/health` e `/actuator/prometheus` ficam em portas dedicadas sem TLS (`9081`–`9084`), nunca expostas no Ingress/API Gateway. O scrape (`9081`–`9084`) e o OTLP (`4317`/`4318`) são liberados exclusivamente entre os SGs das 4 apps e o SG do ADOT. | [rede.tf](../infra/ecs/observabilidade/rede.tf) e [observabilidade.tftest.hcl](../infra/ecs/observabilidade/tests/observabilidade.tftest.hcl) |
| **4** | **Permissões IAM concentradas no coletor ADOT** | As 4 aplicações Java **não** recebem permissões IAM de observabilidade. Somente a task role `<prefixo>-adot-collector` possui ações explícitas (sem curingas `*` em ações e sem acesso ao Secrets Manager) para Logs EMF, X-Ray e descoberta ECS. | [adot.tf](../infra/ecs/observabilidade/adot.tf#L96-L143) |
| **5** | **Curadoria em duas camadas contra ruído e custo** | Métricas customizadas no CloudWatch são cobradas por série temporal. Na origem, cada serviço Java usa `MeterFilter` em modo *allowlist* (`PERMITIDAS`); no coletor, o exporter `awsemf` aplica `NoDimensionRollup` e `metric_declarations` explícitas. | `ObservabilidadeConfig.java` (4 apps) e [adot-config.yaml.tpl](../infra/ecs/observabilidade/adot-config.yaml.tpl) |
| **6** | **Sigilo financeiro e de dados pessoais (PRD §8 / RNF-009)** | Logs estruturados em formato ECS proíbem valores monetários, descrições, motivos de estorno, tokens, URLs pré-assinadas, senhas, nomes e e-mails. No pipeline de traces, `attributes/sanitizar_prd8` remove `url.query`, `http.target` e `db.statement` antes de enviar ao X-Ray. | [adot-config.yaml.tpl](../infra/ecs/observabilidade/adot-config.yaml.tpl#L75-L83) e [verificar-logs.sh](../infra/scripts/verificar-logs.sh) |
| **7** | **Trace ID compatível com X-Ray e falha isolada do coletor** | `xrayIdGenerator()` grava o epoch timestamp nos 8 primeiros caracteres hex do `trace_id`, formato exigido pelo AWS X-Ray. O envio OTLP vem desligado localmente (`OTEL_TRACING_ENABLED=false`) e ligado no ECS com amostragem de `10%`. Se o coletor cair, o registro de lançamentos continua normalmente. | `ObservabilidadeConfig.java` (4 apps) e [RastreamentoLigadoIT.java](../backend/core-api/src/test/java/br/com/fluxocaixa/core/application/RastreamentoLigadoIT.java) |
| **8** | **Composite Alarms P1 contra *alert storm*** | Os alarmes críticos das APIs e do pipeline CQRS não têm `alarm_actions` diretas: são consolidados em 2 Composite Alarms P1 (`apis-indisponiveis` e `pipeline-cqrs-degradado`), gerando um único acionamento crítico por domínio. O único filho direto é `adot-collector-sem-tarefas`. | [alarmes.tf](../infra/ecs/observabilidade/alarmes.tf#L173-L204) |
| **9** | **Separação estrita entre Terraform e deploy ECS** | O Terraform (`infra/ecs/observabilidade/`) cria apenas infraestrutura (SSM, Cloud Map, IAM, SGs, Log Groups, SNS, Alarmes, Metric Filters, Consultas e Dashboards). O deploy do contêiner `adot-collector` sai exclusivamente do workflow `deploy-ecs-adot-collector.yml`. | [terraform-ecs-observabilidade.yml](../.github/workflows/terraform-ecs-observabilidade.yml) e [deploy-ecs-adot-collector.yml](../.github/workflows/deploy-ecs-adot-collector.yml) |

> **Nota sobre cardinalidade e custos:** como `dimension_rollup_option` está fixado em `NoDimensionRollup`, nenhuma combinação extra de dimensões é gerada automaticamente pelo CloudWatch EMF. Sempre que uma nova métrica ou tag for criada no código Java, ela precisa ser explicitamente liberada nas duas camadas (veja [Como adicionar uma nova métrica](#como-adicionar-uma-nova-métrica)).

---

## 3. Detalhamento dos 5 Passos Decididos e Implantados

### Passo 1 — Coleta de Métricas com ADOT Collector (`Prometheus → CloudWatch EMF`)

#### 1.1 Especificação do Serviço `adot-collector` no ECS Fargate

Definida em [task-definition.json](../infra/ecs/manifestos/adot-collector/task-definition.json) e [service.json](../infra/ecs/manifestos/adot-collector/service.json):

| Atributo | Valor | Motivo |
| :--- | :--- | :--- |
| Arquitetura / Compute | Fargate `ARM64`, `256` CPU (0,25 vCPU), `512` MB RAM | Baixo custo e aderência às demais tarefas ARM64 do cluster |
| Capacidades Linux | `drop: ["ALL"]` | Menor privilégio no contêiner |
| Rede | Subnets privadas, `assignPublicIp: DISABLED` | Acesso à AWS via NAT (porta `443`); nunca exposto publicamente |
| Volume | Volume efêmero `tmp` montado em `/tmp` | Necessário para o `ecs_observer` gravar `/tmp/ecs_sd_targets.yaml` na imagem `FROM scratch` |
| Configuração | SSM Parameter `/<prefixo>/observabilidade/adot-config` injetado em `AOT_CONFIG_CONTENT` | Permite versionar e atualizar a configuração fora da imagem |
| Healthcheck | `CMD /healthcheck` (extensão `health_check` em `0.0.0.0:13133`) | `interval: 10s`, `timeout: 5s`, `retries: 5`, `startPeriod: 30s` |
| Deploy / Resiliência | `desiredCount: 1`, `minimumHealthyPercent: 0`, `maximumPercent: 100`, `deploymentCircuitBreaker` com rollback | Evita dois coletores duplicando scrape no mesmo serviço |
| Portas expostas (internas) | `4317` (OTLP gRPC), `4318` (OTLP HTTP), `13133` (healthcheck) | Protegidas por Security Group |

#### 1.2 Pipeline de Métricas no `adot-config.yaml.tpl`

Em [adot-config.yaml.tpl](../infra/ecs/observabilidade/adot-config.yaml.tpl):

- **Descoberta automática (`ecs_observer`):** consulta a API do ECS a cada `30s`, grava `/tmp/ecs_sd_targets.yaml` (no volume efêmero `/tmp`) e identifica automaticamente as tasks das 4 aplicações via `task_definitions` (com `arn_pattern: '.*:task-definition/<prefixo>-<app>:[0-9]+$'` e `container_name_pattern: '^app$'`, ignorando o contêiner init `preparar`).
- **Coleta (`prometheus`):** `scrape_interval` padrão de `30s` (configurável por `var.intervalo_coleta`, ex.: `15s`, `30s`, `60s`), `scrape_timeout: 10s`, `metrics_path: /actuator/prometheus`, relabeling de `ClusterName` e `ServiceName`.
- **Processamento:**
  - `memory_limiter`: `check_interval: 5s`, `limit_mib: 384`, `spike_limit_mib: 64` (margem segura dentro dos `512` MB da task).
  - `batch`: `timeout: 30s`, `send_batch_size: 1000`.
- **Exportação (`awsemf`):** grava eventos JSON EMF no log group `/aws/ecs/containerinsights/<prefixo>/prometheus` (stream `adot-emf`), publicando métricas no namespace `FluxoCaixa/Aplicacao` com `dimension_rollup_option: NoDimensionRollup`.

#### 1.3 Portas de Gestão e Regras de Rede (`rede.tf`)

| Serviço | Porta de Gestão (Scrape) | Caminho | Origem Permitida |
| :--- | :-: | :--- | :--- |
| `core-api` | `9081` | `/actuator/prometheus` | Apenas SG `adot-collector` |
| `producer-outbox-relay` | `9082` | `/actuator/prometheus` | Apenas SG `adot-collector` |
| `consumer-consolidation-data` | `9083` | `/actuator/prometheus` | Apenas SG `adot-collector` |
| `reports-api` | `9084` | `/actuator/prometheus` | Apenas SG `adot-collector` |

- Saída do ADOT: porta `443` (`0.0.0.0/0` via NAT) para CloudWatch Logs EMF, X-Ray e APIs ECS/EC2; mais egress específico para `9081`–`9084` em cada SG de aplicação.
- Entrada no ADOT: portas `4317` e `4318` liberadas exclusivamente para os 4 SGs das aplicações Java (8 regras em `aws_vpc_security_group_ingress_rule.adot_otlp`).

#### 1.4 Roles IAM (`adot.tf`)

| Role / Policy | Uso | Permissões Principais |
| :--- | :--- | :--- |
| `<prefixo>-adot-execucao` | `executionRoleArn` da task | `logs:CreateLogStream`, `logs:PutLogEvents` no log group `/ecs/<prefixo>/adot-collector` e `ssm:GetParameters` apenas no ARN do parâmetro `adot-config` |
| `<prefixo>-adot-collector` | `taskRoleArn` da task | `logs:CreateLogGroup/PutLogEvents/CreateLogStream/DescribeLogStreams` no log group EMF; `logs:DescribeLogGroups` com condição regional (`us-east-2`); `xray:PutTraceSegments/PutTelemetryRecords/GetSamplingRules/GetSamplingTargets/GetSamplingStatisticSummaries`; `ecs:ListTasks/DescribeTasks/DescribeTaskDefinition/ListServices/DescribeServices` e `ec2:DescribeInstances` |
| `deploy-adot-collector` (na role do GitHub) | Workflow de deploy | Apenas `iam:PassRole` nas duas roles acima, com condição `iam:PassedToService = ecs-tasks.amazonaws.com` |

---

### Passo 2 — Rastreamento Distribuído OpenTelemetry (`OTLP → AWS X-Ray`)

#### 2.1 Descoberta Interna via AWS Cloud Map

Definida em [adot.tf](../infra/ecs/observabilidade/adot.tf#L49-L69):
- Namespace DNS privado na VPC: `observabilidade.<prefixo>.interno`.
- Serviço registrado: `adot` (`routing_policy = MULTIVALUE`, registro `A` com `ttl = 10s`).
- Endpoint OTLP interno entregue às 4 aplicações: `http://adot.observabilidade.<prefixo>.interno:4317` (gRPC).

#### 2.2 Propagação Ponta a Ponta (HTTP → PostgreSQL → RabbitMQ → MongoDB)

```mermaid
sequenceDiagram
    participant C as Cliente
    participant CORE as core-api
    participant PG as PostgreSQL (outbox_event)
    participant RELAY as producer-outbox-relay
    participant MQ as RabbitMQ
    participant CONS as consumer-consolidation-data
    participant MDB as MongoDB
    participant ADOT as ADOT Collector (sanitizar_prd8)
    participant XRAY as AWS X-Ray

    C->>CORE: "POST /v1/transactions (traceparent, X-Correlation-Id)"
    Note over CORE: RequestContextFilter sincroniza MDC (trace_id, span_id, correlation_id)
    CORE->>PG: Grava lancamento_caixa + outbox_event (traceparent, correlation_id)
    CORE-->>C: "201 Created (X-Correlation-Id, Cache-Control: no-store)"
    CORE--)ADOT: Span OTLP gRPC :4317 (sampling 10%)

    RELAY->>PG: Le lote PENDING (FOR UPDATE SKIP LOCKED)
    Note over RELAY: PublicarOutbox le traceparent e propaga em headers AMQP
    RELAY->>MQ: Publish (correlation_id, traceparent)
    RELAY--)ADOT: Span OTLP gRPC :4317

    MQ->>CONS: Consume consolidation.transactions.q
    Note over CONS: ConsolidacaoListener extrai traceparent e abre span CONSUMER (consolidation.process)
    CONS->>MDB: Transacao atomica (controle + deduplicacao + saldo + extrato)
    CONS-->>MQ: ACK apos commit
    CONS--)ADOT: Span OTLP gRPC :4317

    ADOT->>ADOT: "Remove url.query, http.target e db.statement"
    ADOT->>XRAY: Segmentos sanitizados
```

#### 2.3 Configuração nas 4 Aplicações Java (Spring Boot 4.2 + OpenTelemetry)

- Dependência Maven em todos os serviços: `org.springframework.boot:spring-boot-starter-opentelemetry`.
- Bloco padrão em `application.yml` (exemplo em `core-api/src/main/resources/application.yml`):

```yaml
management:
  tracing:
    export:
      enabled: ${OTEL_TRACING_ENABLED:false}
    sampling:
      probability: ${OTEL_SAMPLING_PROBABILITY:0.1}
  opentelemetry:
    enabled: ${OTEL_TRACING_ENABLED:false}
    tracing:
      export:
        otlp:
          endpoint: ${OTEL_EXPORTER_OTLP_ENDPOINT:http://localhost:4317}
          transport: grpc
  logging:
    export:
      otlp:
        enabled: false
  otlp:
    metrics:
      export:
        enabled: false
```

- **Variáveis de ambiente nas task definitions ECS** (nos 4 serviços):
  - `OTEL_TRACING_ENABLED=true`
  - `OTEL_EXPORTER_OTLP_ENDPOINT=http://adot.observabilidade.${PREFIXO}.interno:4317`
  - `OTEL_SAMPLING_PROBABILITY=0.1`
- **Customizações em `ObservabilidadeConfig.java`:**
  - `geradorIdXray()` usa `xrayIdGenerator()` para prefixar todo `trace_id` com 8 dígitos hexadecimais do timestamp Unix atual, garantindo aceitação nativa pelo AWS X-Ray.
  - `ignorarRotasInternas()` (`ObservationPredicate` em `core-api` e `reports-api`) suprime spans de `/actuator`, `/swagger-ui` e `/v3/api-docs`.
- **Sanitização no ADOT (`attributes/sanitizar_prd8`):** remove `url.query`, `http.target` e `db.statement` antes da exportação para o X-Ray, evitando vazamento de filtros financeiros ou parâmetros SQL (PRD §8).
- **Resiliência:** com `OTEL_TRACING_ENABLED=true` e coletor inacessível (`http://127.0.0.1:1`), o registro continua funcionando normalmente e mantendo o `traceparent` de origem com um novo span, verificado por [RastreamentoLigadoIT.java](../backend/core-api/src/test/java/br/com/fluxocaixa/core/application/RastreamentoLigadoIT.java).

---

### Passo 3 — Alarmes CloudWatch (SLOs, Pipeline CQRS, Saturação, Dados e Borda)

Todos os alarmes estão em [alarmes.tf](../infra/ecs/observabilidade/alarmes.tf) e apontam para âncoras específicas em [docs/runbooks/observabilidade.md](runbooks/observabilidade.md).

#### 3.1 Composite Alarms P1 (Sem *Alert Storm*)

Os alarmes filhos listados abaixo **não** possuem `alarm_actions` individuais (exceto `adot-collector-sem-tarefas`). Apenas os dois Composite Alarms notificam o tópico SNS crítico:

| Composite Alarm P1 | Alarmes Filhos Agregados | Regra |
| :--- | :--- | :--- |
| `<prefixo>-P1-apis-indisponiveis` | `core-api-sem-tarefas`, `reports-api-sem-tarefas`, `core-api-erro-5xx`, `reports-api-erro-5xx` | `OR` entre qualquer filho |
| `<prefixo>-P1-pipeline-cqrs-degradado` | `producer-outbox-relay-sem-tarefas`, `consumer-consolidation-data-sem-tarefas`, `outbox-falhos`, `outbox-espera-alta`, `outbox-cdc-wal-retido`, `consolidacao-dlq`, `consolidacao-atraso-alto` | `OR` entre qualquer filho |

**Alarmes filhos P1:**

| Alarme | Métrica / Expressão | Limiar Padrão | Janela | `treat_missing_data` | Runbook |
| :--- | :--- | :--- | :--- | :--- | :--- |
| `*-<app>-erro-5xx` (`core-api`, `reports-api`) | `100 * (FILL(erros, 0) / IF(total > 0, total, 1))` (`outcome=SERVER_ERROR`) | `> 1.0%` | 3/3 × 60 s | `notBreaching` | `#api-erro-5xx` |
| `*-<svc>-sem-tarefas` (4 apps Java) | `ECS/ContainerInsights` `RunningTaskCount` (`Minimum`) | `< 1` | 2 × 60 s | `breaching` | `#ecs-sem-tarefas` |
| `*-adot-collector-sem-tarefas` *(notifica SNS crítico direto)* | `ECS/ContainerInsights` `RunningTaskCount` (`Minimum`) | `< 1` | 2 × 60 s | `breaching` | `#ecs-sem-tarefas` |
| `*-outbox-falhos` | `outbox_falhos` (`Maximum`) | `> 0` | 1/1 × 60 s | `notBreaching` | `#outbox-falhos` |
| `*-outbox-espera-alta` | `outbox_espera_seconds` (`Maximum`) | `> 30 s` | 3/3 × 60 s | `notBreaching` | `#outbox-espera-alta` |
| `*-outbox-cdc-wal-retido` | `outbox_cdc_retido_bytes` (`Maximum`) | `> 512 MB` (`536870912`) | 3/3 × 60 s | `notBreaching` | `#outbox-cdc-wal-retido` |
| `*-consolidacao-dlq` | `consolidacao_dlq_total` (`Sum`) | `> 0` | 1/1 × 60 s | `notBreaching` | `#consolidacao-dlq` |
| `*-consolidacao-atraso-alto` | `consolidacao_atraso_seconds_max` (`Maximum`) | `> 30 s` | 3/3 × 60 s | `notBreaching` | `#consolidacao-atraso-alto` |

#### 3.2 Alarmes P2 / Aviso (SNS `<prefixo>-alertas-aviso`)

| Alarme | Métrica / Expressão | Limiar Padrão | Janela | Runbook |
| :--- | :--- | :--- | :--- | :--- |
| `*-core-api-latencia-alta` | `FILL(duracao, 0) / IF(total > 0, total, 1)` | `> 0.5 s` | 3/5 × 60 s | `#api-latencia-alta` |
| `*-reports-api-latencia-alta` | `FILL(duracao, 0) / IF(total > 0, total, 1)` | `> 1.0 s` | 3/5 × 60 s | `#api-latencia-alta` |
| `*-<app>-hikari-pendente` (`core-api`, `producer-outbox-relay`) | `hikaricp_connections_pending` (`Maximum`) | `> 0` | 3/5 × 60 s | `#hikari-pendente` |
| `*-outbox-pendentes-alto` | `outbox_pendentes` (`Maximum`) | `> 500` | 3/5 × 60 s | `#outbox-espera-alta` |
| `*-exportacoes-abandonadas` | `exportacoes_processadas_total` (`resultado=abandonada`, `Sum`) | `> 0` | 1/1 × 300 s | `#exportacoes-falhas` |
| `*-<app>-cpu-alta` (4 apps Java) | `100 * (CpuUtilized / IF(CpuReserved > 0, CpuReserved, 1))` | `> 85%` | 5/5 × 60 s | `#ecs-saturacao` |
| `*-<app>-memoria-alta` (4 apps Java) | `100 * (MemoryUtilized / IF(MemoryReserved > 0, MemoryReserved, 1))` | `> 85%` | 5/5 × 60 s | `#ecs-saturacao` |
| `*-<app>-logs-erros-pico` (4 apps Java) | `FluxoCaixa/Aplicacao/Logs` `log_erros_<app>` (`Sum`) | `>= 10` | 1/1 × 300 s | `#logs-erros-pico` |
| `*-adot-erros-log` | `FluxoCaixa/Aplicacao/Logs` `adot_collector_erros` (`Sum`) | `>= 5` | 1/1 × 300 s | `#adot-saude` |

#### 3.3 Alarmes Condicionais de Dados e Borda

| Alarme | Condição de Criação | Métrica | Limiar Padrão | Janela | Destino SNS | Runbook |
| :--- | :--- | :--- | :--- | :--- | :--- | :--- |
| `*-postgres-cpu-alta` | `habilitar_alarmes_dados = true` | `AWS/RDS` `CPUUtilization` | `> 80%` | 3/5 × 60 s | Aviso | `#dados-postgres` |
| `*-postgres-disco-baixo` | `habilitar_alarmes_dados = true` | `AWS/RDS` `FreeStorageSpace` | `< 5 GB` | 2/2 × 300 s | **Crítico** | `#dados-postgres` |
| `*-documentdb-cpu-alta` | `habilitar_alarmes_dados = true` | `AWS/DocDB` `CPUUtilization` | `> 80%` | 3/5 × 60 s | Aviso | `#dados-documentdb` |
| `*-rabbitmq-fila-alta` | `habilitar_alarmes_dados = true` | `AWS/AmazonMQ` `MessageReadyCount` | `> 1000` | 3/5 × 60 s | Aviso | `#dados-rabbitmq` |
| `*-rabbitmq-memoria-alta` | `habilitar_alarmes_dados = true` | `100 * (RabbitMQMemUsed / RabbitMQMemLimit)` | `> 80%` | 3/3 × 60 s | **Crítico** | `#dados-rabbitmq` |
| `*-redis-memoria-alta` | `habilitar_alarmes_dados && habilitar_alarmes_redis` | `AWS/ElastiCache` `DatabaseMemoryUsagePercentage` | `> 85%` | 3/5 × 60 s | Aviso | `#dados-redis` |
| `*-apigw-5xx` | `api_gateway_id != ""` | `100 * (5xx / Count)` (`AWS/ApiGateway`) | `> 1.0%` | 3/3 × 60 s | **Crítico** | `#api-erro-5xx` |
| `*-alb-5xx` | `alb_arn_suffix != ""` | `HTTPCode_ELB_5XX_Count + HTTPCode_Target_5XX_Count` | `> 5` | 3/3 × 60 s | **Crítico** | `#api-erro-5xx` |

#### 3.4 Limiares Configuráveis (`var.limiares`)

Todos os 14 limiares podem ser sobrescritos via `var.limiares` em [variables.tf](../infra/ecs/observabilidade/variables.tf#L76-L96):

| Campo | Valor Padrão | Campo | Valor Padrão |
| :--- | ---: | :--- | ---: |
| `erro_5xx_pct` | `1.0` (%) | `ecs_cpu_pct` | `85` (%) |
| `core_api_latencia_media_s` | `0.5` (s) | `ecs_memoria_pct` | `85` (%) |
| `reports_api_latencia_media_s` | `1.0` (s) | `postgres_cpu_pct` | `80` (%) |
| `outbox_espera_max_s` | `30` (s) | `postgres_espaco_livre_bytes` | `5368709120` (5 GB) |
| `outbox_pendentes_aviso` | `500` (msgs) | `rabbitmq_fila_pronta` | `1000` (msgs) |
| `outbox_cdc_retido_bytes` | `536870912` (512 MB) | `rabbitmq_memoria_pct` | `80` (%) |
| `consolidacao_atraso_max_s` | `30` (s) | `redis_memoria_pct` | `85` (%) |

---

### Passo 4 — Notificações SNS Seguras e Runbooks Operacionais

#### 4.1 Tópicos e Políticas SNS (`sns.tf`)

Definidos em [sns.tf](../infra/ecs/observabilidade/sns.tf):
- **Dois tópicos:** `<prefixo>-alertas-criticos` (P1) e `<prefixo>-alertas-aviso` (P2), ambos criptografados com KMS (`alias/aws/sns`).
- **Políticas de tópico:**
  - `PermitirPublicacaoCloudWatch`: libera `sns:Publish` exclusivamente para `cloudwatch.amazonaws.com` com condição `aws:SourceAccount = <conta>`.
  - `ExigirTls`: aplica `Deny` explícito a qualquer `sns:Publish` com `aws:SecureTransport = false`.
- **Inscrições:**
  - `email_critico` e `email_aviso`: listas de e-mail via protocolo `email` (exigem confirmação manual após o `apply`).
  - `webhook_critico`: endpoint opcional `https://` (validado em `variables.tf`) para integração com Chatbot, PagerDuty ou Opsgenie.
  - No GitHub Actions, esses endereços ficam em **segredos** (não em variáveis), pois o repositório é público e os logs mascaram cada e-mail individualmente.

#### 4.2 Runbooks Vinculados (`docs/runbooks/observabilidade.md`)

Cada alarme inclui no campo `alarm_description` o link direto para uma das **19 seções** de [docs/runbooks/observabilidade.md](runbooks/observabilidade.md) (2 Composite Alarms P1 + 17 alarmes específicos), todas estruturadas em *Impacto*, *Diagnóstico rápido*, *Mitigação* e *Critério de resolução*:

`#p1-apis-indisponiveis`, `#p1-pipeline-cqrs-degradado`, `#api-erro-5xx`, `#api-latencia-alta`, `#ecs-sem-tarefas`, `#ecs-saturacao`, `#outbox-falhos`, `#outbox-espera-alta`, `#outbox-cdc-wal-retido`, `#consolidacao-dlq`, `#consolidacao-atraso-alto`, `#hikari-pendente`, `#exportacoes-falhas`, `#logs-erros-pico`, `#adot-saude`, `#dados-postgres`, `#dados-documentdb`, `#dados-rabbitmq`, `#dados-redis`.

---

### Passo 5 — Logs Estruturados, Metric Filters, Logs Insights e Dashboards

#### 5.1 Logs Estruturados (ECS JSON)

Todas as 4 aplicações Java usam `logging.structured.format.console: ecs`, escrevendo JSON nos log groups `/ecs/<prefixo>/<app>` (retenção padrão: `30` dias via `var.retencao_logs_dias`). O filtro [RequestContextFilter.java](../backend/core-api/src/main/java/br/com/fluxocaixa/core/infrastructure/web/RequestContextFilter.java) (e o equivalente na `reports-api`) e o [ConsolidacaoListener.java](../backend/consumer-consolidation-data/src/main/java/br/com/fluxocaixa/consolidation/infrastructure/messaging/ConsolidacaoListener.java) preenchem no MDC: `correlation_id`, `traceparent`, `trace_id` e `span_id`.

#### 5.2 Os 5 Metric Filters (`logs_filtros.tf`)

Publicados no namespace `FluxoCaixa/Aplicacao/Logs` (derivado de `${var.namespace_metricas}/Logs`):

| Metric Filter | Log Group Monitorado | Padrão | Métrica Gerada |
| :--- | :--- | :--- | :--- |
| `*-erros-log-core-api` | `/ecs/<prefixo>/core-api` | `{ $.log.level = "ERROR" }` | `log_erros_core_api` |
| `*-erros-log-producer-outbox-relay` | `/ecs/<prefixo>/producer-outbox-relay` | `{ $.log.level = "ERROR" }` | `log_erros_producer_outbox_relay` |
| `*-erros-log-consumer-consolidation-data` | `/ecs/<prefixo>/consumer-consolidation-data` | `{ $.log.level = "ERROR" }` | `log_erros_consumer_consolidation_data` |
| `*-erros-log-reports-api` | `/ecs/<prefixo>/reports-api` | `{ $.log.level = "ERROR" }` | `log_erros_reports_api` |
| `*-erros-log-adot-collector` | `/ecs/<prefixo>/adot-collector` | `?error ?ERROR ?failed ?"dropping data"` | `adot_collector_erros` |

#### 5.3 As 5 Consultas Salvas no CloudWatch Logs Insights (`logs_filtros.tf`)

| Nome | Log Groups | Finalidade |
| :--- | :--- | :--- |
| `<prefixo>/01-rastrear-por-trace-id` | 4 apps Java | Reconstrói a linha do tempo cronológica de uma requisição/evento por `trace_id` (limite 200) |
| `<prefixo>/02-erros-recentes-por-servico` | 4 apps Java | Agrupa logs `ERROR` por `service.name`, `log.logger` e `error.type` |
| `<prefixo>/03-falhas-pipeline-cqrs-outbox-dlq` | `producer-outbox-relay`, `consumer-consolidation-data` | Lista eventos `WARN`/`ERROR` do pipeline assíncrono |
| `<prefixo>/04-exportacoes-falhas-e-cache-reports` | `reports-api` | Filtra `WARN`/`ERROR` e mensagens de `Exportação` ou `Cache ignorado` |
| `<prefixo>/05-saude-adot-collector` | `adot-collector` | Identifica `error`, `warn`, `failed` e `dropping data` no coletor |

#### 5.4 Os 3 CloudWatch Dashboards (`dashboards.tf`)

| Dashboard | Widgets Principais |
| :--- | :--- |
| **`<prefixo>-01-executivo-slos`** | Status dos Alarmes Críticos (P1), Requisições HTTP por Serviço, Taxa de Erro HTTP 5xx (%), Latência Média HTTP (s), Latência Máxima HTTP (s), Lançamentos e Estornos (Negócio), Cache de Relatórios, Exportações de Relatórios — e, quando configurados, **API Gateway** (volume/erros) e **ALB** (volume/5XX/tempo de resposta) |
| **`<prefixo>-02-pipeline-cqrs-e-dados`** | Outbox (pendentes, espera, falhos), Outbox (publicação, retentativas, duração do lote), Outbox CDC (atraso e WAL retido em bytes), Consolidação (atraso e duração máxima em s), Consolidação (processados, retentativas e DLQ) — e, quando habilitados, **RDS PostgreSQL**, **DocumentDB**, **Amazon MQ RabbitMQ** e **ElastiCache Redis** |
| **`<prefixo>-03-infraestrutura-ecs-e-adot`** | ECS Tarefas em Execução, ECS CPU Utilizada vs Reservada, ECS Memória Utilizada vs Reservada, JVM Heap Usado e Máximo (bytes), JVM GC Pause Max / Threads / CPU Processo, HikariCP (ativas, pendentes, máximas), Erros em Logs (Metric Filters) e Últimos Logs `ERROR` (4 apps Java) |

---

## 4. Passo a Passo Completo para Implantar Observabilidade e Monitoramento

Siga as etapas abaixo em ordem. O caminho oficial é pelo **GitHub Actions** (conforme [docs/terraform-actions.md](terraform-actions.md) e [infra/ecs/GITHUB.md](../infra/ecs/GITHUB.md)); a execução local do Terraform está incluída apenas como referência.

### Etapa 1 — Pré-requisitos e Permissões IAM

1. **Plataforma ECS aplicada em `us-east-2`:** o módulo `infra/ecs/terraform` já deve ter sido aplicado e possuir o state `fluxo-caixa/ecs.tfstate` no S3 (pois a observabilidade lê `terraform output -json dados` da plataforma).
2. **Permissões IAM adicionais para a role/usuário do Terraform:** além de `iam:*` (no prefixo `fluxo-caixa-*`), `ec2:*` e `logs:*`, garanta:
   - `ssm:PutParameter`, `ssm:GetParameter`, `ssm:DeleteParameter`, `ssm:AddTagsToResource`, `ssm:ListTagsForResource` em `arn:aws:ssm:us-east-2:*:parameter/fluxo-caixa/observabilidade/*`
   - `servicediscovery:*`
   - `cloudwatch:*` (alarmes, composite alarms e dashboards)
   - `sns:*` (no prefixo `fluxo-caixa-alertas-*`)
   - `logs:PutMetricFilter`, `logs:DeleteMetricFilter`, `logs:DescribeMetricFilters`, `logs:PutQueryDefinition`, `logs:DeleteQueryDefinition`, `logs:DescribeQueryDefinitions`
3. **Ferramentas na máquina do operador (para validação pós-apply):** AWS CLI v2 autenticado, `jq`, Python 3.9+ e (opcional, para testes locais) Terraform `1.17.3` (mínimo `1.11+`).

### Etapa 2 — Configurar Variáveis e Segredos no GitHub Actions

No repositório, acesse **Settings → Environments → `aws-infra`**:

**Segredos obrigatórios** (já existentes após preparar `infra/terraform-github`):
- `TF_STATE_BUCKET` — bucket S3 do state Terraform.
- `TF_AWS_ROLE_ARN` — role OIDC usada pelos workflows Terraform.

**Segredos opcionais de notificação** (sempre como *Secrets*, nunca como *Variables*, pois o repositório é público):

| Segredo | Formato / Exemplo |
| :--- | :--- |
| `TF_EMAILS_ALERTA_CRITICO` | `["plantao-sre@empresa.com.br"]` *(array JSON válido)* |
| `TF_EMAILS_ALERTA_AVISO` | `["time-plataforma@empresa.com.br"]` *(array JSON válido)* |
| `TF_WEBHOOK_ALERTA_CRITICO` | `https://exemplo.com/webhook/fluxo-caixa` *(deve iniciar com `https://`)* |

**Variáveis opcionais** (em *Environment variables* do ambiente `aws-infra`; se vazias, usam o padrão do Terraform):

| Variável | Padrão | Quando Ajustar |
| :--- | :--- | :--- |
| `TF_NAMESPACE_METRICAS` | `FluxoCaixa/Aplicacao` | Se quiser separar namespaces por ambiente |
| `TF_IMAGEM_ADOT` | `public.ecr.aws/aws-observability/aws-otel-collector:latest` | **Em produção, fixe uma tag** (ex.: `...:v0.50.0`) |
| `TF_INTERVALO_COLETA` | `30s` | Formato `<N>s` (ex.: `15s`, `30s`, `60s`) |
| `TF_RETENCAO_LOGS_DIAS` | `30` | Ajustar conforme política de retenção e custo |
| `TF_HABILITAR_ALARMES_DADOS` | `true` | **Defina `false` em homologação com `infra/ecs/conteineres`** (sem RDS/DocumentDB/Amazon MQ/ElastiCache gerenciados) |
| `TF_HABILITAR_ALARMES_REDIS` | `true` | Defina `false` se o cache Redis não estiver criado |
| `TF_API_GATEWAY_ID` | `""` | Informar saída `api_id` de `infra/ecs/api-gateway` para ativar alarme 5XX e widget do API Gateway |
| `TF_ALB_ARN_SUFFIX` | `""` | Informar sufixo do ALB (`app/<nome>/<id>`) para ativar alarme 5XX e widget do ALB |
| `TF_LIMIARES` | `{}` | Objeto HCL em uma linha, ex.: `{ erro_5xx_pct = 1.0, outbox_espera_max_s = 30, consolidacao_atraso_max_s = 30 }` |

### Etapa 3 — Provisionar a Infraestrutura com Terraform

#### Opção A — Via GitHub Actions (Recomendado)

1. Acesse **Actions → Terraform ECS - observabilidade → Run workflow** na branch `main`.
2. Execute primeiro com `acao = plan` e revise atentamente os recursos que serão criados.
3. Execute novamente com `acao = apply`:
   - Na **primeira criação** (state vazio), a trava [conferir_plano.py](../infra/scripts/conferir_plano.py) exige digitar `CRIAR ecs-observabilidade` no campo **confirmar**.
   - Se um plano futuro excluir ou recriar recursos, será exigido `EXCLUIR ecs-observabilidade`.
4. Aprove a execução no ambiente `aws-infra` quando solicitado.
5. Ao concluir, abra o passo **Mostrar as saídas** e copie o objeto JSON da saída **`deploy`** (contém `REGIAO`, `CLUSTER`, `PREFIXO`, `SUBNET_A`, `SUBNET_B`, `IMAGEM`, `EXECUTION_ROLE_ARN`, `TASK_ROLE_ARN`, `LOG_GROUP`, `SSM_CONFIG_ARN`, `SECURITY_GROUP` e `REGISTRO_ARN`).

#### Opção B — Via Terraform Local (Referência)

> O state em produção é gerenciado no S3 pelo workflow acima. Use este fluxo apenas em ambiente isolado ou antes da migração do state.

```bash
# 1. Exportar os dados da plataforma ECS
terraform -chdir=infra/ecs/terraform output -json dados > infra/ecs/observabilidade/plataforma.json

# 2. Preparar variáveis locais (fora do Git)
cd infra/ecs/observabilidade
cp terraform.tfvars.example terraform.tfvars
# Edite terraform.tfvars: e-mails SNS, api_gateway_id, alb_arn_suffix e habilitar_alarmes_dados

# 3. Planejar e aplicar
terraform init
terraform plan -out obs.tfplan
terraform apply obs.tfplan

# 4. Gerar o JSON para o deploy do coletor
terraform output -json deploy
```

### Etapa 4 — Configurar o Segredo e Implantar o `adot-collector` no ECS

1. No GitHub, acesse **Settings → Environments → `aws` → Environment secrets**.
2. Crie (ou atualize) o segredo **`ECS_SAIDAS_OBSERVABILIDADE`** colando exatamente o JSON da saída **`deploy`** obtido na Etapa 3. *(O segredo `AWS_ROLE_ARN` já deve existir neste ambiente.)*
3. Acesse **Actions → Deploy ECS - adot-collector → Run workflow** na branch `main`.
   - O workflow executa `python3 infra/scripts/ecs_observabilidade.py deploy`, que registra a task definition ARM64, cria ou atualiza o serviço `adot-collector` no cluster ECS com rollback automático e aguarda a estabilização.

### Etapa 5 — Ativar a Telemetria nas 4 Aplicações Java

As 4 task definitions em `infra/ecs/manifestos/<app>/task-definition.json` declaram:
- `OTEL_TRACING_ENABLED=true`
- `OTEL_EXPORTER_OTLP_ENDPOINT=http://adot.observabilidade.${PREFIXO}.interno:4317`
- `OTEL_SAMPLING_PROBABILITY=0.1`

> **Atenção:** o script `infra/scripts/ecs.py` **omite** essas três variáveis ao montar as task definitions enquanto **`RASTREAMENTO_HABILITADO=true`** não estiver definido no ambiente (`ECS_AMBIENTE`).

1. Com o `adot-collector` já no ar (Etapa 4), acrescente **`RASTREAMENTO_HABILITADO=true`** ao segredo **`ECS_AMBIENTE`** do ambiente `aws` no GitHub (em vez de `false`).
2. Reimplante as 4 aplicações Java pelos respectivos workflows individuais (**Deploy ECS - `core-api`**, **`producer-outbox-relay`**, **`consumer-consolidation-data`** e **`reports-api`**) para ativar o envio OTLP → AWS X-Ray.

### Etapa 6 — Validação Pós-Implantação (Checklist Completo)

1. **Confirmar inscrições SNS:** abra as caixas de entrada dos e-mails cadastrados em `TF_EMAILS_ALERTA_CRITICO` e `TF_EMAILS_ALERTA_AVISO` e clique no link de confirmação da AWS. Sem isso, os alertas não serão entregues.
2. **Conferir o serviço `adot-collector` no ECS:**
   ```bash
   aws ecs describe-services --region us-east-2 \
     --cluster fluxo-caixa --services adot-collector \
     --query 'services[0].{status:status,running:runningCount,desired:desiredCount,rollout:deployments[0].rolloutState}'
   ```
   Esperado: `status: ACTIVE`, `running: 1`, `desired: 1`, `rollout: COMPLETED`.
3. **Conferir logs do coletor** (`/ecs/fluxo-caixa/adot-collector`) garantindo ausência de erros de `ecs_observer`, `awsemf`, `awsxray` ou `dropping data`.
4. **Confirmar chegada de métricas EMF no CloudWatch:**
   ```bash
   aws cloudwatch list-metrics --region us-east-2 --namespace FluxoCaixa/Aplicacao
   ```
   Devem aparecer métricas JVM/HTTP/HikariCP e métricas de negócio (`lancamentos_registrados_total`, `outbox_pendentes`, `consolidacao_atraso_seconds`, `relatorio_cache_total`, etc.).
5. **Confirmar traces no AWS X-Ray:** gere uma requisição de negócio (ex.: registro de lançamento ou consulta de relatório) e consulte em `us-east-2`:
   ```bash
   aws xray get-trace-summaries --region us-east-2 \
     --start-time "$(date -u -v-15M +%Y-%m-%dT%H:%M:%SZ)" \
     --end-time "$(date -u +%Y-%m-%dT%H:%M:%SZ)"
   ```
   *(No Linux, substitua `-v-15M` por `-d '15 minutes ago'`.)* Confirme no console X-Ray que `url.query`, `http.target` e `db.statement` **não** estão presentes nos segmentos.
6. **Validar Logs Insights e Dashboards:** execute as 5 consultas salvas (`fluxo-caixa/01-...` a `05-...`) e abra os 3 dashboards (`01-executivo-slos`, `02-pipeline-cqrs-e-dados`, `03-infraestrutura-ecs-e-adot`) no console CloudWatch em `us-east-2`.
7. **Testar notificação SNS de ponta a ponta (e retornar a `OK`):**
   ```bash
   # Disparar alarme de teste
   aws cloudwatch set-alarm-state --region us-east-2 \
     --alarm-name fluxo-caixa-adot-erros-log \
     --state-value ALARM --state-reason "Teste de notificacao SNS"

   # Após confirmar o recebimento do e-mail/alerta, retornar para OK:
   aws cloudwatch set-alarm-state --region us-east-2 \
     --alarm-name fluxo-caixa-adot-erros-log \
     --state-value OK --state-reason "Fim do teste de notificacao SNS"
   ```

### Etapa 7 — Atualização e Remoção Segura

- **Atualizar limiares, dashboards, alarmes ou config do ADOT:**
  1. Altere as variáveis/arquivos e rode `plan` → `apply` no workflow **Terraform ECS - observabilidade**.
  2. Se a mudança alterou `adot-config.yaml.tpl` (parâmetro SSM), rode novamente **Deploy ECS - adot-collector** para que a tarefa releia o novo `AOT_CONFIG_CONTENT`.
- **Remover completamente (ordem inversa da criação):**
  1. Remova o serviço ECS do coletor (com confirmação interativa):
     ```bash
     python3 infra/scripts/ecs_observabilidade.py remover
     ```
  2. Rode o workflow **Terraform ECS - observabilidade** com `acao = destroy` e `confirmar = DESTRUIR ecs-observabilidade`.

---

## 5. Catálogo Completo de Métricas Curadas

### 5.1 Métricas Comuns às 4 Aplicações Java

Tag comum injetada por `MeterFilter.commonTags`: **`application`** (`core-api`, `producer-outbox-relay`, `consumer-consolidation-data` ou `reports-api`).

| Nome Micrometer | Nome Prometheus / EMF | Dimensões no EMF | Descrição |
| :--- | :--- | :--- | :--- |
| `jvm.memory.used` | `jvm_memory_used_bytes` | `[application, area]` | Memória JVM usada (`heap` / `nonheap`) |
| `jvm.memory.max` | `jvm_memory_max_bytes` | `[application, area]` | Memória máxima configurada da JVM |
| `jvm.gc.pause` | `jvm_gc_pause_seconds.*` | `[application]` | Pausas de Garbage Collection |
| `jvm.threads.live` | `jvm_threads_live_threads` | `[application]` | Threads ativas na JVM |
| `process.cpu.usage` | `process_cpu_usage` | `[application]` | Uso de CPU pelo processo Java |
| `system.cpu.usage` | `system_cpu_usage` | `[application]` | Uso de CPU do sistema/contêiner |

### 5.2 Métricas Específicas por Serviço

#### `core-api` ([ObservabilidadeConfig.java](../backend/core-api/src/main/java/br/com/fluxocaixa/core/infrastructure/observability/ObservabilidadeConfig.java))

| Métrica Micrometer | Tipo | Tags / Dimensões | Buckets SLO / Notas |
| :--- | :--- | :--- | :--- |
| `http.server.requests` | Timer | `uri`, `method`, `status`, `outcome` | `50ms`, `100ms`, `250ms`, `500ms`, `1s`, `2s`. Exclui `/actuator`, `/swagger-ui`, `/v3/api-docs`, `UNKNOWN`, `NOT_FOUND`. |
| `hikaricp.connections.{active,pending,max,timeout,acquire}` | Gauge/Counter/Timer | `pool` | Monitora saturação do pool PostgreSQL (`max-pool-size: 10`). |
| `lancamentos.registrados` | Counter | `tipo` (`ENTRADA`/`SAIDA`), `idempotente` (`true`/`false`) | Emitida em `RegistrarLancamento`. |
| `lancamentos.estornados` | Counter | `idempotente` (`true`/`false`) | Emitida em `EstornarLancamento`. |

#### `producer-outbox-relay` ([ObservabilidadeConfig.java](../backend/producer-outbox-relay/src/main/java/br/com/fluxocaixa/relay/infrastructure/observability/ObservabilidadeConfig.java))

| Métrica Micrometer | Tipo | Tags / Dimensões | Buckets SLO / Notas |
| :--- | :--- | :--- | :--- |
| `hikaricp.connections.{active,pending,max,timeout,acquire}` | Gauge/Counter/Timer | `pool` | Monitora saturação do pool PostgreSQL. |
| `outbox.pendentes` | Gauge | `application` | `SELECT count(*) FROM outbox_event WHERE status = 'PENDING'` ([Agendador.java](../backend/producer-outbox-relay/src/main/java/br/com/fluxocaixa/relay/infrastructure/Agendador.java)). |
| `outbox.espera` (`seconds`) | Gauge | `application` | Idade em segundos do evento `PENDING` mais antigo. |
| `outbox.falhos` | Gauge | `application` | Eventos com status `FAILED` (exigem correção manual). |
| `outbox.publicados` | Counter | `application` | Eventos confirmados pelo RabbitMQ por instância ([PublicarOutbox.java](../backend/producer-outbox-relay/src/main/java/br/com/fluxocaixa/relay/application/usecases/PublicarOutbox.java)). |
| `outbox.retentativas` | Counter | `application` | Eventos reagendados para nova tentativa de publicação. |
| `outbox.lote.duracao` | Timer | `application` | `50ms`, `200ms`, `1s`, `5s`, `30s` — duração para publicar e confirmar um lote. |
| `outbox.modo` | Gauge | `tipo` (`SCHEDULE`/`CDC`) | Valor constante `1` indicando o modo ativo ([ConfiguracaoOutbox.java](../backend/producer-outbox-relay/src/main/java/br/com/fluxocaixa/relay/infrastructure/ConfiguracaoOutbox.java)). |
| `outbox.cdc.atraso` (`bytes`) | Gauge | `application` | Somente em `CDC`: `pg_wal_lsn_diff(pg_current_wal_lsn(), confirmed_flush_lsn)`. |
| `outbox.cdc.retido` (`bytes`) | Gauge | `application` | Somente em `CDC`: `pg_wal_lsn_diff(pg_current_wal_lsn(), restart_lsn)`. |

#### `consumer-consolidation-data` ([ObservabilidadeConfig.java](../backend/consumer-consolidation-data/src/main/java/br/com/fluxocaixa/consolidation/infrastructure/observability/ObservabilidadeConfig.java))

| Métrica Micrometer | Tipo | Tags / Dimensões | Buckets SLO / Notas |
| :--- | :--- | :--- | :--- |
| `consolidacao.atraso` | Timer | `application` | `1s`, `5s`, `15s`, `30s`, `60s` — tempo do registro até a consolidação (SLO `NFR-004`). |
| `consolidacao.duracao` | Timer | `application` | `50ms`, `200ms`, `1s`, `5s`, `30s` — tempo de processamento por evento. |
| `consolidacao.dlq` | Counter | `application` | Mensagens enviadas à DLQ após 5 tentativas. |
| `consolidacao.processados` | Counter | `resultado` (`aplicado`/`duplicado`) | Emitida em [ConsolidarLancamento.java](../backend/consumer-consolidation-data/src/main/java/br/com/fluxocaixa/consolidation/application/usecases/ConsolidarLancamento.java). |
| `consolidacao.retentativas` | Counter | `motivo` (`banco_indisponivel`/`erro_processamento`) | Emitida em [ConsolidacaoListener.java](../backend/consumer-consolidation-data/src/main/java/br/com/fluxocaixa/consolidation/infrastructure/messaging/ConsolidacaoListener.java). |

#### `reports-api` ([ObservabilidadeConfig.java](../backend/reports-api/src/main/java/br/com/fluxocaixa/reports/infrastructure/observability/ObservabilidadeConfig.java))

| Métrica Micrometer | Tipo | Tags / Dimensões | Buckets SLO / Notas |
| :--- | :--- | :--- | :--- |
| `http.server.requests` | Timer | `uri`, `method`, `status`, `outcome` | `50ms`, `100ms`, `250ms`, `500ms`, `1s`, `2s`. Exclui rotas internas. |
| `relatorio.cache` | Counter | `resultado` (`hit`/`miss`/`erro_leitura`/`erro_gravacao`/`desligado`) | Emitida em [RelatorioCache.java](../backend/reports-api/src/main/java/br/com/fluxocaixa/reports/infrastructure/cache/RelatorioCache.java). |
| `exportacoes.solicitadas` | Counter | `application` | Emitida em [Exportacoes.java](../backend/reports-api/src/main/java/br/com/fluxocaixa/reports/application/usecases/Exportacoes.java). |
| `exportacoes.processadas` | Counter | `resultado` (`concluida`/`falha`/`abandonada`) | Emitida em [ProcessarExportacoes.java](../backend/reports-api/src/main/java/br/com/fluxocaixa/reports/application/usecases/ProcessarExportacoes.java). |
| `exportacoes.duracao` | Timer | `application` | `200ms`, `1s`, `5s`, `15s`, `60s` — geração e envio do CSV/PDF ao S3/MinIO. |

### Como Adicionar uma Nova Métrica

1. Registrar o `Counter`/`Timer`/`Gauge` no caso de uso ou componente com tags de **baixa cardinalidade** (nunca `empresa_id`, `usuario_id`, `lancamento_id` ou valores monetários).
2. Adicionar o nome Micrometer no conjunto `PERMITIDAS` do `ObservabilidadeConfig.java` do serviço correspondente (sem isso, o `MeterFilter` descarta a métrica).
3. Adicionar o seletor regex e as dimensões exatas em `exporters.awsemf.metric_declarations` no arquivo [adot-config.yaml.tpl](../infra/ecs/observabilidade/adot-config.yaml.tpl).
4. Atualizar o `ObservabilidadeConfigTest` do serviço e [test_ecs_observabilidade.py](../infra/scripts/test_ecs_observabilidade.py).

---

## 6. Monitoramento Local, Kubernetes e Auditoria de Logs

### 6.1 Endpoints de Métricas e Regras Prometheus

No ambiente local (Compose ou `kind`), os endpoints Prometheus ficam acessíveis nas mesmas portas internas:
- `http://localhost:9081/actuator/prometheus` (`core-api`)
- `http://localhost:9082/actuator/prometheus` (`producer-outbox-relay`)
- `http://localhost:9083/actuator/prometheus` (`consumer-consolidation-data`)
- `http://localhost:9084/actuator/prometheus` (`reports-api`)
- `http://localhost:15692/metrics/detailed?family=queue_coarse_metrics` (RabbitMQ)

As **6 regras de alerta Prometheus** em [infra/observabilidade/alertas.yml](../infra/observabilidade/alertas.yml):

| Alerta | Expressão | Duração | Severidade | Finalidade |
| :--- | :--- | :--- | :--- | :--- |
| `ConsolidacaoAtrasada` | `max(consolidacao_atraso_seconds_max) > 60` | `1m` | `warning` | Lançamentos acima da meta de 60 s (`NFR-004`) |
| `FilaDeConsolidacaoParada` | `max by (queue) (min_over_time(rabbitmq_detailed_queue_messages{queue="consolidation.transactions.q"}[2m])) > 0` | `1m` | `critical` | Consolidação parada (cobre ausência de métricas da app) |
| `OutboxPendente` | `max(outbox_espera_seconds) > 60` | `1m` | `critical` | Evento sem publicar há mais de 60 s |
| `RelaySemMetricas` | `absent(outbox_pendentes)` | `2m` | `critical` | Nenhuma réplica do relay respondendo |
| `OutboxComFalha` | `max(outbox_falhos) > 0` | imediato | `critical` | Eventos `FAILED` exigem correção manual |
| `MensagensNaDlq` | `max by (queue) (rabbitmq_detailed_queue_messages{queue="consolidation.transactions.dlq"}) > 0` | imediato | `critical` | Lançamentos falharam 5 vezes e estão fora do saldo |

### 6.2 Auditoria de Vazamento em Logs (`verificar-logs.sh`)

O script [verificar-logs.sh](../infra/scripts/verificar-logs.sh) valida o **NFR-009** e a proteção de dados da gestão de usuários no ambiente local (Compose ou `kind`):

1. Registra um lançamento com valor e descrição aleatórios únicos, estorna com motivo único e força um erro proposital (`400`/`422`) para testar logs de falha.
2. Cadastra um usuário com nome e e-mail únicos, provoca conflito `409`, gera nova senha provisória e desabilita o usuário.
3. Consulta relatórios, exporta CSV e PDF e baixa o PDF usando a URL pré-assinada.
4. Coleta os últimos 10 minutos de logs de `core-api`, `producer-outbox-relay`, `consumer-consolidation-data`, `reports-api`, `frontend`, `postgres`, `mongo`, `rabbitmq`, `redis`, `minio`, `keycloak` e (no `kind`) `traefik`.
5. Falha se **qualquer** ocorrência de valor (inteiro/formatado), descrição, motivo de estorno, nome, e-mail, senha provisória, assinatura do JWT ou parâmetro `X-Amz-Signature` aparecer em qualquer log. Também garante que a coleta realmente funcionou procurando o ID do lançamento nos logs da consolidação.

---

## 7. Suíte de Testes Automatizados e Diagnóstico Rápido

### 7.1 Comandos de Teste

| Camada | Comando | O que Valida |
| :--- | :--- | :--- |
| **Terraform (sem conta AWS)** | `terraform -chdir=infra/ecs/observabilidade test` | SGs sem CIDR, template SSM (`ecs_observer`, `9081`–`9084`, `awsemf`, `awsxray`, `NoDimensionRollup`, `us-east-2`), IAM sem curingas/Secrets Manager, KMS+TLS no SNS, Composite Alarms sem *alert storm*, JSON dos 3 dashboards, 5 metric filters e 5 consultas |
| **Deploy ADOT e Runbooks** | `python3 infra/scripts/test_ecs_observabilidade.py` | Execução restrita ao GitHub Actions, manifestos `adot-collector`, variáveis OTEL nas 4 apps, criação/atualização/remoção simuladas e âncoras de `docs/runbooks/observabilidade.md` |
| **Unitários Backend** | `mvn -f backend/pom.xml test` | `ObservabilidadeConfigTest`, `LancamentoMetricasTest`, `PublicarOutboxMetricasTest`, `ConsolidarLancamentoMetricasTest`, `ExportacaoMetricasTest`, `RelatorioCacheTest`, `RequestContextFilterTracingTest`, `ConsolidacaoListenerTracingTest` |
| **Integração Tracing** | `mvn -f backend/pom.xml verify -pl core-api -am -Dit.test=RastreamentoLigadoIT` | Registro normal com `OTEL_TRACING_ENABLED=true` e coletor offline, preservando `trace_id` com novo `span_id` |
| **Regras Prometheus** | `promtool test rules infra/observabilidade/alertas.test.yml` | Disparo e não-disparo dos 6 alertas Prometheus |
| **Auditoria de Logs (local)** | `infra/scripts/verificar-logs.sh` | Ausência de dados financeiros, pessoais, senhas, tokens e assinaturas em todos os logs |

### 7.2 Diagnóstico Rápido na Implantação

| Sintoma | Causa Mais Provável | Ação |
| :--- | :--- | :--- |
| Workflow `terraform-ecs-observabilidade.yml` falha na validação dos e-mails | Formato fora de array JSON | Informar `["a@empresa.com", "b@empresa.com"]` no segredo `TF_EMAILS_ALERTA_*` |
| `adot-collector` falha ao iniciar no ECS | Falta permissão `ssm:GetParameters` ou JSON `ECS_SAIDAS_OBSERVABILIDADE` desatualizado | Conferir logs em `/ecs/<prefixo>/adot-collector` e atualizar o segredo com a última saída `deploy` |
| Nenhuma métrica em `FluxoCaixa/Aplicacao` | `ecs_observer` sem permissão ou SG bloqueando `9081`–`9084` | Conferir logs do ADOT (`05-saude-adot-collector`) e se a task definition das apps segue o padrão `<prefixo>-<app>:<revisão>` |
| Traces não aparecem no AWS X-Ray | Apps ainda sem redeploy após criar o Cloud Map, ou `sampling=0.1` em volume muito baixo | Confirmar `OTEL_TRACING_ENABLED=true` e `OTEL_EXPORTER_OTLP_ENDPOINT` na task definition ativa das 4 apps e gerar mais requisições |
| Alarmes de RDS/DocumentDB/RabbitMQ/Redis em `INSUFFICIENT_DATA` na homologação | Ambiente usa `infra/ecs/conteineres` (não gerenciados) | Definir `TF_HABILITAR_ALARMES_DADOS=false` no ambiente `aws-infra` e reaplicar o módulo |

---

## 8. Mapa de Arquivos no Repositório

| Área | Arquivo |
| :--- | :--- |
| **Terraform AWS** | [README](../infra/ecs/observabilidade/README.md), [adot.tf](../infra/ecs/observabilidade/adot.tf), [adot-config.yaml.tpl](../infra/ecs/observabilidade/adot-config.yaml.tpl), [rede.tf](../infra/ecs/observabilidade/rede.tf), [sns.tf](../infra/ecs/observabilidade/sns.tf), [alarmes.tf](../infra/ecs/observabilidade/alarmes.tf), [logs_filtros.tf](../infra/ecs/observabilidade/logs_filtros.tf), [dashboards.tf](../infra/ecs/observabilidade/dashboards.tf), [variables.tf](../infra/ecs/observabilidade/variables.tf), [outputs.tf](../infra/ecs/observabilidade/outputs.tf), [terraform.tfvars.example](../infra/ecs/observabilidade/terraform.tfvars.example), [observabilidade.tftest.hcl](../infra/ecs/observabilidade/tests/observabilidade.tftest.hcl) |
| **Deploy e Workflows** | [terraform-ecs-observabilidade.yml](../.github/workflows/terraform-ecs-observabilidade.yml), [deploy-ecs-adot-collector.yml](../.github/workflows/deploy-ecs-adot-collector.yml), [ecs_observabilidade.py](../infra/scripts/ecs_observabilidade.py), [test_ecs_observabilidade.py](../infra/scripts/test_ecs_observabilidade.py), [adot-collector/task-definition.json](../infra/ecs/manifestos/adot-collector/task-definition.json), [adot-collector/service.json](../infra/ecs/manifestos/adot-collector/service.json) |
| **Task Definitions (OTEL)** | [core-api](../infra/ecs/manifestos/core-api/task-definition.json), [producer-outbox-relay](../infra/ecs/manifestos/producer-outbox-relay/task-definition.json), [consumer-consolidation-data](../infra/ecs/manifestos/consumer-consolidation-data/task-definition.json), [reports-api](../infra/ecs/manifestos/reports-api/task-definition.json) |
| **Backend — Config e Tracing** | `core-api`: [ObservabilidadeConfig](../backend/core-api/src/main/java/br/com/fluxocaixa/core/infrastructure/observability/ObservabilidadeConfig.java), [RequestContextFilter](../backend/core-api/src/main/java/br/com/fluxocaixa/core/infrastructure/web/RequestContextFilter.java), [RastreamentoLigadoIT](../backend/core-api/src/test/java/br/com/fluxocaixa/core/application/RastreamentoLigadoIT.java) · `relay`: [ObservabilidadeConfig](../backend/producer-outbox-relay/src/main/java/br/com/fluxocaixa/relay/infrastructure/observability/ObservabilidadeConfig.java), [PublicarOutbox](../backend/producer-outbox-relay/src/main/java/br/com/fluxocaixa/relay/application/usecases/PublicarOutbox.java), [Agendador](../backend/producer-outbox-relay/src/main/java/br/com/fluxocaixa/relay/infrastructure/Agendador.java), [ConfiguracaoOutbox](../backend/producer-outbox-relay/src/main/java/br/com/fluxocaixa/relay/infrastructure/ConfiguracaoOutbox.java) · `consolidation`: [ObservabilidadeConfig](../backend/consumer-consolidation-data/src/main/java/br/com/fluxocaixa/consolidation/infrastructure/observability/ObservabilidadeConfig.java), [ConsolidacaoListener](../backend/consumer-consolidation-data/src/main/java/br/com/fluxocaixa/consolidation/infrastructure/messaging/ConsolidacaoListener.java), [ConsolidarLancamento](../backend/consumer-consolidation-data/src/main/java/br/com/fluxocaixa/consolidation/application/usecases/ConsolidarLancamento.java) · `reports-api`: [ObservabilidadeConfig](../backend/reports-api/src/main/java/br/com/fluxocaixa/reports/infrastructure/observability/ObservabilidadeConfig.java), [RelatorioCache](../backend/reports-api/src/main/java/br/com/fluxocaixa/reports/infrastructure/cache/RelatorioCache.java), [Exportacoes](../backend/reports-api/src/main/java/br/com/fluxocaixa/reports/application/usecases/Exportacoes.java), [ProcessarExportacoes](../backend/reports-api/src/main/java/br/com/fluxocaixa/reports/application/usecases/ProcessarExportacoes.java) |
| **Local / K8s e Auditoria** | [alertas.yml](../infra/observabilidade/alertas.yml), [alertas.test.yml](../infra/observabilidade/alertas.test.yml), [verificar-logs.sh](../infra/scripts/verificar-logs.sh) |
| **Runbooks** | [docs/runbooks/observabilidade.md](runbooks/observabilidade.md) |
