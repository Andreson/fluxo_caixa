output "namespace_metricas" {
  description = "Namespace do CloudWatch Metrics que recebe as métricas via EMF."
  value       = var.namespace_metricas
}

output "log_group_emf" {
  description = "Log Group onde o ADOT grava os eventos JSON em formato EMF."
  value       = aws_cloudwatch_log_group.emf.name
}

output "ssm_config_arn" {
  description = "ARN do parâmetro SSM com a configuração do ADOT Collector."
  value       = aws_ssm_parameter.adot_config.arn
}

output "otlp_endpoint" {
  description = "Endpoint OTLP gRPC interno para o Passo 2 (traces X-Ray)."
  value       = "http://adot.${local.dominio_obs}:4317"
}

output "sns_critico_arn" {
  description = "ARN do tópico SNS para alertas críticos (P1)."
  value       = aws_sns_topic.critico.arn
}

output "sns_aviso_arn" {
  description = "ARN do tópico SNS para alertas de aviso (P2)."
  value       = aws_sns_topic.aviso.arn
}

output "alarmes_compostos" {
  description = "Nomes dos Composite Alarms P1 que agregam disponibilidade das APIs e pipeline CQRS."
  value = {
    apis_indisponiveis      = aws_cloudwatch_composite_alarm.apis_indisponiveis.alarm_name
    pipeline_cqrs_degradado = aws_cloudwatch_composite_alarm.pipeline_cqrs_degradado.alarm_name
  }
}

output "dashboards" {
  description = "Nomes e URLs dos 3 dashboards CloudWatch criados na região da plataforma."
  value = {
    executivo = {
      nome = aws_cloudwatch_dashboard.executivo.dashboard_name
      url  = "https://${local.plataforma.regiao}.console.aws.amazon.com/cloudwatch/home?region=${local.plataforma.regiao}#dashboards:name=${aws_cloudwatch_dashboard.executivo.dashboard_name}"
    }
    pipeline_cqrs = {
      nome = aws_cloudwatch_dashboard.pipeline_cqrs.dashboard_name
      url  = "https://${local.plataforma.regiao}.console.aws.amazon.com/cloudwatch/home?region=${local.plataforma.regiao}#dashboards:name=${aws_cloudwatch_dashboard.pipeline_cqrs.dashboard_name}"
    }
    infraestrutura = {
      nome = aws_cloudwatch_dashboard.infraestrutura.dashboard_name
      url  = "https://${local.plataforma.regiao}.console.aws.amazon.com/cloudwatch/home?region=${local.plataforma.regiao}#dashboards:name=${aws_cloudwatch_dashboard.infraestrutura.dashboard_name}"
    }
  }
}

output "consultas_logs_insights" {
  description = "Nomes das 5 consultas salvas no CloudWatch Logs Insights."
  value = [
    aws_cloudwatch_query_definition.rastrear_trace.name,
    aws_cloudwatch_query_definition.erros_por_servico.name,
    aws_cloudwatch_query_definition.falhas_cqrs.name,
    aws_cloudwatch_query_definition.exportacoes_e_cache.name,
    aws_cloudwatch_query_definition.saude_adot.name,
  ]
}

output "deploy" {
  description = "Valores lidos por infra/scripts/ecs_observabilidade.py."
  value = {
    REGIAO             = local.plataforma.regiao
    CLUSTER            = local.plataforma.prefixo
    PREFIXO            = local.plataforma.prefixo
    SUBNET_A           = local.plataforma.subnets[0]
    SUBNET_B           = local.plataforma.subnets[1]
    IMAGEM             = var.imagem_adot
    EXECUTION_ROLE_ARN = aws_iam_role.adot_execucao.arn
    TASK_ROLE_ARN      = aws_iam_role.adot.arn
    LOG_GROUP          = aws_cloudwatch_log_group.adot.name
    SSM_CONFIG_ARN     = aws_ssm_parameter.adot_config.arn
    SECURITY_GROUP     = aws_security_group.adot.id
    REGISTRO_ARN       = aws_service_discovery_service.adot.arn
  }
}
