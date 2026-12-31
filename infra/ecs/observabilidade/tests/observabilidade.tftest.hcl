# Roda sem conta AWS: terraform test

mock_provider "aws" {
  mock_data "aws_caller_identity" {
    defaults = { account_id = "123456789012" }
  }
  mock_resource "aws_security_group" {
    defaults = { id = "sg-adot" }
  }
  mock_resource "aws_cloudwatch_log_group" {
    defaults = { arn = "arn:aws:logs:us-east-2:123456789012:log-group:/aws/ecs/containerinsights/fluxo-caixa/prometheus" }
  }
  mock_resource "aws_ssm_parameter" {
    defaults = { arn = "arn:aws:ssm:us-east-2:123456789012:parameter/fluxo-caixa/observabilidade/adot-config" }
  }
  mock_resource "aws_service_discovery_private_dns_namespace" {
    defaults = { id = "ns-123" }
  }
  mock_resource "aws_service_discovery_service" {
    defaults = { arn = "arn:aws:servicediscovery:us-east-2:123456789012:service/srv-123" }
  }
  mock_resource "aws_iam_role" {
    defaults = { arn = "arn:aws:iam::123456789012:role/fluxo-caixa-adot-collector" }
  }
  mock_resource "aws_sns_topic" {
    defaults = { arn = "arn:aws:sns:us-east-2:123456789012:fluxo-caixa-alertas" }
  }
  mock_resource "aws_cloudwatch_metric_alarm" {
    defaults = { arn = "arn:aws:cloudwatch:us-east-2:123456789012:alarm:fluxo-caixa-metric" }
  }
  mock_resource "aws_cloudwatch_composite_alarm" {
    defaults = { arn = "arn:aws:cloudwatch:us-east-2:123456789012:alarm:fluxo-caixa-composite" }
  }
  mock_resource "aws_cloudwatch_dashboard" {
    defaults = { dashboard_arn = "arn:aws:cloudwatch::123456789012:dashboard/fluxo-caixa" }
  }
  mock_resource "aws_cloudwatch_log_metric_filter" {}
  mock_resource "aws_cloudwatch_query_definition" {
    defaults = { query_definition_id = "qd-123" }
  }
}

variables {
  plataforma_arquivo = "tests/plataforma.json"
}

run "libera_portas_de_gestao_e_otlp_apenas_entre_sgs" {
  assert {
    condition     = toset(keys(aws_vpc_security_group_ingress_rule.app_do_adot)) == toset(["core-api", "producer-outbox-relay", "consumer-consolidation-data", "reports-api"])
    error_message = "As 4 aplicações Java devem liberar scrape apenas para o ADOT."
  }
  assert {
    condition     = alltrue([for r in aws_vpc_security_group_ingress_rule.app_do_adot : r.cidr_ipv4 == null && r.referenced_security_group_id == "sg-adot"])
    error_message = "As portas de gestão não podem ser abertas para endereços CIDR."
  }
  assert {
    condition     = length(aws_vpc_security_group_ingress_rule.adot_otlp) == 8 && alltrue([for r in aws_vpc_security_group_ingress_rule.adot_otlp : r.cidr_ipv4 == null])
    error_message = "As portas OTLP (4317/4318) devem aceitar apenas os SGs das 4 aplicações Java."
  }
}

run "config_ssm_contem_scrape_emf_e_xray" {
  assert {
    condition = (
      strcontains(aws_ssm_parameter.adot_config.value, "ecs_observer") &&
      strcontains(aws_ssm_parameter.adot_config.value, "9081") &&
      strcontains(aws_ssm_parameter.adot_config.value, "9082") &&
      strcontains(aws_ssm_parameter.adot_config.value, "9083") &&
      strcontains(aws_ssm_parameter.adot_config.value, "9084") &&
      strcontains(aws_ssm_parameter.adot_config.value, "FluxoCaixa/Aplicacao") &&
      strcontains(aws_ssm_parameter.adot_config.value, "NoDimensionRollup") &&
      strcontains(aws_ssm_parameter.adot_config.value, "awsemf") &&
      strcontains(aws_ssm_parameter.adot_config.value, "awsxray") &&
      strcontains(aws_ssm_parameter.adot_config.value, "us-east-2")
    )
    error_message = "A configuração do ADOT deve cobrir as 4 apps, EMF, X-Ray e us-east-2."
  }
}

run "role_adot_nao_le_segredos_nem_tem_curingas_de_escrita" {
  assert {
    condition = alltrue(flatten([
      for s in jsondecode(aws_iam_role_policy.adot.policy).Statement : [
        for a in s.Action : !startswith(a, "secretsmanager:") && !strcontains(a, "*")
      ]
    ]))
    error_message = "A role do ADOT não pode ler segredos nem usar curingas nas ações."
  }
}

run "sns_usa_kms_tls_e_restricao_ao_cloudwatch" {
  assert {
    condition     = aws_sns_topic.critico.kms_master_key_id == "alias/aws/sns" && aws_sns_topic.aviso.kms_master_key_id == "alias/aws/sns"
    error_message = "Os tópicos SNS devem usar criptografia KMS."
  }
  assert {
    condition = alltrue([
      for p in aws_sns_topic_policy.alertas :
      strcontains(p.policy, "cloudwatch.amazonaws.com") &&
      strcontains(p.policy, "aws:SourceAccount") &&
      strcontains(p.policy, "aws:SecureTransport")
    ])
    error_message = "As políticas SNS devem restringir publicação ao CloudWatch da conta e exigir TLS."
  }
}

run "composite_alarms_p1_evitam_alert_storm" {
  assert {
    condition     = length(aws_cloudwatch_composite_alarm.apis_indisponiveis.alarm_actions) == 1 && length(aws_cloudwatch_composite_alarm.pipeline_cqrs_degradado.alarm_actions) == 1
    error_message = "Os 2 Composite Alarms P1 devem disparar no tópico SNS crítico."
  }
  assert {
    condition = alltrue([
      for a in aws_cloudwatch_metric_alarm.api_erro_5xx : try(length(a.alarm_actions), 0) == 0
    ]) && try(length(aws_cloudwatch_metric_alarm.outbox_falhos.alarm_actions), 0) == 0 && try(length(aws_cloudwatch_metric_alarm.consolidacao_dlq.alarm_actions), 0) == 0
    error_message = "Os alarmes filhos dos Composite Alarms P1 não devem ter alarm_actions diretas."
  }
  assert {
    condition     = length(aws_cloudwatch_metric_alarm.ecs_sem_tarefas["adot-collector"].alarm_actions) == 1
    error_message = "O alarme do ADOT Collector deve acionar diretamente o SNS crítico."
  }
}

run "dashboards_e_filtros_de_log_validos" {
  assert {
    condition = (
      length(jsondecode(aws_cloudwatch_dashboard.executivo.dashboard_body).widgets) >= 8 &&
      length(jsondecode(aws_cloudwatch_dashboard.pipeline_cqrs.dashboard_body).widgets) >= 8 &&
      length(jsondecode(aws_cloudwatch_dashboard.infraestrutura.dashboard_body).widgets) == 8 &&
      strcontains(aws_cloudwatch_dashboard.executivo.dashboard_body, "us-east-2") &&
      strcontains(aws_cloudwatch_dashboard.executivo.dashboard_body, "FluxoCaixa/Aplicacao")
    )
    error_message = "Os 3 dashboards devem conter JSON válido apontando para us-east-2 e FluxoCaixa/Aplicacao."
  }
  assert {
    condition = alltrue(flatten([
      for w in jsondecode(aws_cloudwatch_dashboard.infraestrutura.dashboard_body).widgets :
      w.type == "metric" ? [for m in w.properties.metrics : !can(tostring(m))] : []
    ]))
    error_message = "Cada entrada de metrics no dashboard infraestrutura deve ser uma lista (evitar flatten recursivo)."
  }
  assert {
    condition     = length(aws_cloudwatch_log_metric_filter.erros_log) == 4 && aws_cloudwatch_log_metric_filter.adot_erros.name != ""
    error_message = "Devem existir 5 metric filters (4 apps Java + ADOT)."
  }
  assert {
    condition     = length(output.consultas_logs_insights) == 5
    error_message = "Devem existir 5 consultas salvas no CloudWatch Logs Insights."
  }
}

run "alarmes_condicionais_sem_dados_e_com_borda" {
  variables {
    habilitar_alarmes_dados = false
    api_gateway_id          = "abc123"
    alb_arn_suffix          = "app/fluxo-caixa/123"
  }

  assert {
    condition     = length(aws_cloudwatch_metric_alarm.postgres_cpu_alta) == 0 && length(aws_cloudwatch_metric_alarm.rabbitmq_memoria_alta) == 0 && length(aws_cloudwatch_metric_alarm.redis_memoria_alta) == 0
    error_message = "Alarmes de dados devem ser omitidos quando habilitar_alarmes_dados = false."
  }
  assert {
    condition     = length(aws_cloudwatch_metric_alarm.apigw_5xx) == 1 && length(aws_cloudwatch_metric_alarm.alb_5xx) == 1
    error_message = "Alarmes de borda devem ser criados quando api_gateway_id e alb_arn_suffix forem informados."
  }
}

run "github_so_repassa_as_roles_do_coletor" {
  assert {
    condition = (
      aws_iam_role_policy.github[0].role == "fluxo-caixa-github-deploy"
      && jsondecode(aws_iam_role_policy.github[0].policy).Statement[0].Action == "iam:PassRole"
      && length(jsondecode(aws_iam_role_policy.github[0].policy).Statement) == 1
    )
    error_message = "O deploy do coletor precisa só de iam:PassRole nas roles dele."
  }
}
