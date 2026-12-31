# Observabilidade no ECS — ADOT Collector (`awsemf` + `awsxray`), Alarmes, SNS e Dashboards

Implementação dos **Passos 1 a 5** na região `us-east-2` (modelo **100% CloudWatch Nativo + AWS X-Ray**):

- **Coletor ADOT (Fargate ARM64):** descobre automaticamente as tasks das 4 aplicações Java via `ecs_observer`, coleta `/actuator/prometheus` (`9081`–`9084`), exporta métricas curadas via **EMF** para `FluxoCaixa/Aplicacao` (`NoDimensionRollup`) e envia traces **OTLP (`:4317`/`:4318`) → AWS X-Ray** (com sanitização PRD §8).
- **SNS e Alertas:** 2 tópicos SNS criptografados (`alertas-criticos` e `alertas-aviso`) com TLS obrigatório e política restrita ao CloudWatch da conta; **2 Composite Alarms P1** (`apis-indisponiveis` e `pipeline-cqrs-degradado`) sem alert storm, alarmes de saturação/dependências (RDS, DocumentDB, RabbitMQ, Redis, API Gateway, ALB) e runbooks em [`../../../docs/runbooks/observabilidade.md`](../../../docs/runbooks/observabilidade.md).
- **Logs Insights, Metric Filters e Dashboards:** 5 Metric Filters de `ERROR`/saúde do ADOT, 5 consultas salvas no Logs Insights e 3 dashboards (`01-executivo-slos`, `02-pipeline-cqrs-e-dados`, `03-infraestrutura-ecs-e-adot`).

| Arquivo | Conteúdo |
| :--- | :--- |
| `adot-config.yaml.tpl` | Configuração do ADOT Collector (`ecs_observer`, `prometheus`, `otlp`, `awsemf`, `awsxray`) |
| `rede.tf` | Security group do ADOT, liberação de `9081`–`9084` nas apps e `4317`/`4318` no ADOT |
| `adot.tf` | Log groups (coletor + EMF), parâmetro SSM, Cloud Map (DNS interno) e IAM Roles |
| `sns.tf` | Tópicos SNS crítico/aviso (KMS), políticas TLS/CloudWatch e inscrições de e-mail/webhook |
| `logs_filtros.tf` | 5 Metric Filters e 5 consultas salvas no CloudWatch Logs Insights |
| `alarmes.tf` | Metric Alarms, 2 Composite Alarms P1 e alarmes condicionais de dados/borda |
| `dashboards.tf` | 3 CloudWatch Dashboards (Executivo/SLOs, Pipeline CQRS/Dados e Infraestrutura/ECS/ADOT) |
| `outputs.tf` | `namespace_metricas`, `sns_*`, `alarmes_compostos`, `dashboards`, `consultas_logs_insights` e `deploy` |

Os manifestos ECS ficam em [`../manifestos/adot-collector/`](../manifestos/adot-collector/) e o deploy usa [`../../scripts/ecs_observabilidade.py`](../../scripts/ecs_observabilidade.py).

## Permissões IAM adicionais para o Terraform

Além de `iam:*` (no prefixo `fluxo-caixa-*`), `ec2:*` e `logs:*` já existentes na política do usuário Terraform, adicione:
- `ssm:PutParameter`, `ssm:GetParameter`, `ssm:DeleteParameter`, `ssm:AddTagsToResource`, `ssm:ListTagsForResource` em `arn:aws:ssm:us-east-2:*:parameter/fluxo-caixa/observabilidade/*`
- `servicediscovery:*`
- `cloudwatch:*` (alarmes, composite alarms e dashboards)
- `sns:*` (no prefixo `fluxo-caixa-alertas-*`)
- `logs:PutMetricFilter`, `logs:DeleteMetricFilter`, `logs:DescribeMetricFilters`, `logs:PutQueryDefinition`, `logs:DeleteQueryDefinition`, `logs:DescribeQueryDefinitions`

## Uso

```bash
terraform -chdir=infra/ecs/terraform output -json dados > infra/ecs/observabilidade/plataforma.json

cd infra/ecs/observabilidade
cp terraform.tfvars.example terraform.tfvars   # preencha e-mails SNS, api_gateway_id e alb_arn_suffix
terraform init
terraform plan -out obs.tfplan
terraform apply obs.tfplan
```

Depois, grave `terraform output -json deploy` no segredo `ECS_SAIDAS_OBSERVABILIDADE` do ambiente `aws` e rode o fluxo *Deploy ECS - adot-collector* ([`deploy-ecs-adot-collector.yml`](../../../.github/workflows/deploy-ecs-adot-collector.yml)). Com o coletor no ar, acrescente `RASTREAMENTO_HABILITADO=true` ao segredo `ECS_AMBIENTE` e implante as aplicações.

Antes do uso real, configure o backend S3 em `versions.tf`.

## Validação pós-apply

1. Confirme as inscrições de e-mail recebidas pelos tópicos SNS (`critico` e `aviso`).
2. Verifique as métricas publicadas pelo ADOT:
   ```bash
   aws cloudwatch list-metrics --region us-east-2 --namespace FluxoCaixa/Aplicacao
   ```
3. Simule um disparo no alarme de teste/aviso para validar entrega SNS:
   ```bash
   aws cloudwatch set-alarm-state --region us-east-2 \
     --alarm-name fluxo-caixa-adot-erros-log \
     --state-value ALARM --state-reason "Teste de notificacao SNS"
   ```
   (Lembre de retornar a `OK` após confirmar o recebimento.)

## Remover

```bash
infra/scripts/ecs_observabilidade.py remover
terraform -chdir=infra/ecs/observabilidade destroy
```

## Testes

```bash
python3 infra/scripts/test_ecs_observabilidade.py
terraform -chdir=infra/ecs/observabilidade test   # usa provider simulado: não precisa de conta AWS
```
