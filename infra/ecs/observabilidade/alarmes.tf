locals {
  apis_http    = toset(["core-api", "reports-api"])
  servicos_ecs = toset(concat(local.apps_java, ["adot-collector"]))
  apps_hikari  = toset(["core-api", "producer-outbox-relay"])
  limiares_latencia = {
    "core-api"    = var.limiares.core_api_latencia_media_s
    "reports-api" = var.limiares.reports_api_latencia_media_s
  }
  runbook_base = "docs/runbooks/observabilidade.md"
}

# ==============================================================================
# Filhos do Composite P1 — APIs (sem alarm_actions diretas para evitar alert storm)
# ==============================================================================

resource "aws_cloudwatch_metric_alarm" "api_erro_5xx" {
  for_each = local.apis_http

  alarm_name          = "${local.nome}-${each.key}-erro-5xx"
  alarm_description   = "Taxa de erro HTTP 5xx acima de ${var.limiares.erro_5xx_pct}% em ${each.key}. Runbook: ${local.runbook_base}#api-erro-5xx"
  comparison_operator = "GreaterThanThreshold"
  evaluation_periods  = 3
  datapoints_to_alarm = 3
  threshold           = var.limiares.erro_5xx_pct
  treat_missing_data  = "notBreaching"

  metric_query {
    id          = "taxa_erro"
    expression  = "100 * (FILL(erros, 0) / IF(total > 0, total, 1))"
    label       = "Taxa 5xx (%)"
    return_data = true
  }

  metric_query {
    id = "erros"
    metric {
      metric_name = "http_server_requests_seconds_count"
      namespace   = var.namespace_metricas
      period      = 60
      stat        = "Sum"
      dimensions = {
        application = each.key
        outcome     = "SERVER_ERROR"
      }
    }
  }

  metric_query {
    id = "total"
    metric {
      metric_name = "http_server_requests_seconds_count"
      namespace   = var.namespace_metricas
      period      = 60
      stat        = "Sum"
      dimensions = {
        application = each.key
      }
    }
  }
}

resource "aws_cloudwatch_metric_alarm" "ecs_sem_tarefas" {
  for_each = local.servicos_ecs

  alarm_name          = "${local.nome}-${each.key}-sem-tarefas"
  alarm_description   = "Nenhuma tarefa em execução no serviço ${each.key}. Runbook: ${local.runbook_base}#ecs-sem-tarefas"
  namespace           = "ECS/ContainerInsights"
  metric_name         = "RunningTaskCount"
  statistic           = "Minimum"
  period              = 60
  evaluation_periods  = 2
  comparison_operator = "LessThanThreshold"
  threshold           = 1
  treat_missing_data  = "breaching"

  dimensions = {
    ClusterName = local.nome
    ServiceName = each.key
  }

  # As 4 apps Java são agrupadas pelos Composite Alarms P1; o ADOT notifica diretamente.
  alarm_actions = each.key == "adot-collector" ? [aws_sns_topic.critico.arn] : []
  ok_actions    = each.key == "adot-collector" ? [aws_sns_topic.critico.arn] : []
}

# ==============================================================================
# Filhos do Composite P1 — Pipeline CQRS (sem alarm_actions diretas)
# ==============================================================================

resource "aws_cloudwatch_metric_alarm" "outbox_falhos" {
  alarm_name          = "${local.nome}-outbox-falhos"
  alarm_description   = "Eventos com status FAILED no outbox exigem correção manual. Runbook: ${local.runbook_base}#outbox-falhos"
  namespace           = var.namespace_metricas
  metric_name         = "outbox_falhos"
  statistic           = "Maximum"
  period              = 60
  evaluation_periods  = 1
  datapoints_to_alarm = 1
  comparison_operator = "GreaterThanThreshold"
  threshold           = 0
  treat_missing_data  = "notBreaching"

  dimensions = {
    application = "producer-outbox-relay"
  }
}

resource "aws_cloudwatch_metric_alarm" "outbox_espera_alta" {
  alarm_name          = "${local.nome}-outbox-espera-alta"
  alarm_description   = "Evento pendente mais antigo no outbox acima de ${var.limiares.outbox_espera_max_s}s. Runbook: ${local.runbook_base}#outbox-espera-alta"
  namespace           = var.namespace_metricas
  metric_name         = "outbox_espera_seconds"
  statistic           = "Maximum"
  period              = 60
  evaluation_periods  = 3
  datapoints_to_alarm = 3
  comparison_operator = "GreaterThanThreshold"
  threshold           = var.limiares.outbox_espera_max_s
  treat_missing_data  = "notBreaching"

  dimensions = {
    application = "producer-outbox-relay"
  }
}

resource "aws_cloudwatch_metric_alarm" "outbox_cdc_wal_retido" {
  alarm_name          = "${local.nome}-outbox-cdc-wal-retido"
  alarm_description   = "WAL retido pelo slot de replicação CDC acima de ${var.limiares.outbox_cdc_retido_bytes} bytes. Runbook: ${local.runbook_base}#outbox-cdc-wal-retido"
  namespace           = var.namespace_metricas
  metric_name         = "outbox_cdc_retido_bytes"
  statistic           = "Maximum"
  period              = 60
  evaluation_periods  = 3
  datapoints_to_alarm = 3
  comparison_operator = "GreaterThanThreshold"
  threshold           = var.limiares.outbox_cdc_retido_bytes
  treat_missing_data  = "notBreaching"

  dimensions = {
    application = "producer-outbox-relay"
  }
}

resource "aws_cloudwatch_metric_alarm" "consolidacao_dlq" {
  alarm_name          = "${local.nome}-consolidacao-dlq"
  alarm_description   = "Mensagens enviadas à DLQ de consolidação. Runbook: ${local.runbook_base}#consolidacao-dlq"
  namespace           = var.namespace_metricas
  metric_name         = "consolidacao_dlq_total"
  statistic           = "Sum"
  period              = 60
  evaluation_periods  = 1
  datapoints_to_alarm = 1
  comparison_operator = "GreaterThanThreshold"
  threshold           = 0
  treat_missing_data  = "notBreaching"

  dimensions = {
    application = "consumer-consolidation-data"
  }
}

resource "aws_cloudwatch_metric_alarm" "consolidacao_atraso_alto" {
  alarm_name          = "${local.nome}-consolidacao-atraso-alto"
  alarm_description   = "Atraso máximo de consolidação acima de ${var.limiares.consolidacao_atraso_max_s}s. Runbook: ${local.runbook_base}#consolidacao-atraso-alto"
  namespace           = var.namespace_metricas
  metric_name         = "consolidacao_atraso_seconds_max"
  statistic           = "Maximum"
  period              = 60
  evaluation_periods  = 3
  datapoints_to_alarm = 3
  comparison_operator = "GreaterThanThreshold"
  threshold           = var.limiares.consolidacao_atraso_max_s
  treat_missing_data  = "notBreaching"

  dimensions = {
    application = "consumer-consolidation-data"
  }
}

# ==============================================================================
# Composite Alarms P1 (único ponto de disparo para o SNS crítico desses grupos)
# ==============================================================================

resource "aws_cloudwatch_composite_alarm" "apis_indisponiveis" {
  alarm_name        = "${local.nome}-P1-apis-indisponiveis"
  alarm_description = "Indisponibilidade ou taxa elevada de erro 5xx em core-api ou reports-api. Runbook: ${local.runbook_base}#p1-apis-indisponiveis"
  alarm_rule = join(" OR ", [
    "ALARM(\"${aws_cloudwatch_metric_alarm.ecs_sem_tarefas["core-api"].alarm_name}\")",
    "ALARM(\"${aws_cloudwatch_metric_alarm.ecs_sem_tarefas["reports-api"].alarm_name}\")",
    "ALARM(\"${aws_cloudwatch_metric_alarm.api_erro_5xx["core-api"].alarm_name}\")",
    "ALARM(\"${aws_cloudwatch_metric_alarm.api_erro_5xx["reports-api"].alarm_name}\")",
  ])

  alarm_actions = [aws_sns_topic.critico.arn]
  ok_actions    = [aws_sns_topic.critico.arn]
}

resource "aws_cloudwatch_composite_alarm" "pipeline_cqrs_degradado" {
  alarm_name        = "${local.nome}-P1-pipeline-cqrs-degradado"
  alarm_description = "Degradação crítica no pipeline CQRS (outbox, CDC ou consolidação). Runbook: ${local.runbook_base}#p1-pipeline-cqrs-degradado"
  alarm_rule = join(" OR ", [
    "ALARM(\"${aws_cloudwatch_metric_alarm.ecs_sem_tarefas["producer-outbox-relay"].alarm_name}\")",
    "ALARM(\"${aws_cloudwatch_metric_alarm.ecs_sem_tarefas["consumer-consolidation-data"].alarm_name}\")",
    "ALARM(\"${aws_cloudwatch_metric_alarm.outbox_falhos.alarm_name}\")",
    "ALARM(\"${aws_cloudwatch_metric_alarm.outbox_espera_alta.alarm_name}\")",
    "ALARM(\"${aws_cloudwatch_metric_alarm.outbox_cdc_wal_retido.alarm_name}\")",
    "ALARM(\"${aws_cloudwatch_metric_alarm.consolidacao_dlq.alarm_name}\")",
    "ALARM(\"${aws_cloudwatch_metric_alarm.consolidacao_atraso_alto.alarm_name}\")",
  ])

  alarm_actions = [aws_sns_topic.critico.arn]
  ok_actions    = [aws_sns_topic.critico.arn]
}

# ==============================================================================
# Alarmes P2 / Aviso (disparam no SNS aviso)
# ==============================================================================

resource "aws_cloudwatch_metric_alarm" "api_latencia_alta" {
  for_each = local.limiares_latencia

  alarm_name          = "${local.nome}-${each.key}-latencia-alta"
  alarm_description   = "Latência média acima de ${each.value}s em ${each.key}. Runbook: ${local.runbook_base}#api-latencia-alta"
  comparison_operator = "GreaterThanThreshold"
  evaluation_periods  = 5
  datapoints_to_alarm = 3
  threshold           = each.value
  treat_missing_data  = "notBreaching"

  metric_query {
    id          = "latencia_media"
    expression  = "FILL(duracao, 0) / IF(total > 0, total, 1)"
    label       = "Latência média (s)"
    return_data = true
  }

  metric_query {
    id = "duracao"
    metric {
      metric_name = "http_server_requests_seconds_sum"
      namespace   = var.namespace_metricas
      period      = 60
      stat        = "Sum"
      dimensions = {
        application = each.key
      }
    }
  }

  metric_query {
    id = "total"
    metric {
      metric_name = "http_server_requests_seconds_count"
      namespace   = var.namespace_metricas
      period      = 60
      stat        = "Sum"
      dimensions = {
        application = each.key
      }
    }
  }

  alarm_actions = [aws_sns_topic.aviso.arn]
  ok_actions    = [aws_sns_topic.aviso.arn]
}

resource "aws_cloudwatch_metric_alarm" "hikari_pendente" {
  for_each = local.apps_hikari

  alarm_name          = "${local.nome}-${each.key}-hikari-pendente"
  alarm_description   = "Threads aguardando conexão no pool HikariCP de ${each.key}. Runbook: ${local.runbook_base}#hikari-pendente"
  namespace           = var.namespace_metricas
  metric_name         = "hikaricp_connections_pending"
  statistic           = "Maximum"
  period              = 60
  evaluation_periods  = 5
  datapoints_to_alarm = 3
  comparison_operator = "GreaterThanThreshold"
  threshold           = 0
  treat_missing_data  = "notBreaching"

  dimensions = {
    application = each.key
  }

  alarm_actions = [aws_sns_topic.aviso.arn]
  ok_actions    = [aws_sns_topic.aviso.arn]
}

resource "aws_cloudwatch_metric_alarm" "outbox_pendentes_alto" {
  alarm_name          = "${local.nome}-outbox-pendentes-alto"
  alarm_description   = "Fila de eventos pendentes no outbox acima de ${var.limiares.outbox_pendentes_aviso}. Runbook: ${local.runbook_base}#outbox-espera-alta"
  namespace           = var.namespace_metricas
  metric_name         = "outbox_pendentes"
  statistic           = "Maximum"
  period              = 60
  evaluation_periods  = 5
  datapoints_to_alarm = 3
  comparison_operator = "GreaterThanThreshold"
  threshold           = var.limiares.outbox_pendentes_aviso
  treat_missing_data  = "notBreaching"

  dimensions = {
    application = "producer-outbox-relay"
  }

  alarm_actions = [aws_sns_topic.aviso.arn]
  ok_actions    = [aws_sns_topic.aviso.arn]
}

resource "aws_cloudwatch_metric_alarm" "exportacoes_abandonadas" {
  alarm_name          = "${local.nome}-exportacoes-abandonadas"
  alarm_description   = "Exportações de relatório abandonadas após esgotar retentativas. Runbook: ${local.runbook_base}#exportacoes-falhas"
  namespace           = var.namespace_metricas
  metric_name         = "exportacoes_processadas_total"
  statistic           = "Sum"
  period              = 300
  evaluation_periods  = 1
  datapoints_to_alarm = 1
  comparison_operator = "GreaterThanThreshold"
  threshold           = 0
  treat_missing_data  = "notBreaching"

  dimensions = {
    application = "reports-api"
    resultado   = "abandonada"
  }

  alarm_actions = [aws_sns_topic.aviso.arn]
  ok_actions    = [aws_sns_topic.aviso.arn]
}

resource "aws_cloudwatch_metric_alarm" "ecs_cpu_alta" {
  for_each = toset(local.apps_java)

  alarm_name          = "${local.nome}-${each.key}-cpu-alta"
  alarm_description   = "CPU do serviço ${each.key} acima de ${var.limiares.ecs_cpu_pct}%. Runbook: ${local.runbook_base}#ecs-saturacao"
  comparison_operator = "GreaterThanThreshold"
  evaluation_periods  = 5
  datapoints_to_alarm = 5
  threshold           = var.limiares.ecs_cpu_pct
  treat_missing_data  = "notBreaching"

  metric_query {
    id          = "cpu_pct"
    expression  = "100 * (utilizado / IF(reservado > 0, reservado, 1))"
    label       = "CPU (%)"
    return_data = true
  }

  metric_query {
    id = "utilizado"
    metric {
      metric_name = "CpuUtilized"
      namespace   = "ECS/ContainerInsights"
      period      = 60
      stat        = "Average"
      dimensions = {
        ClusterName = local.nome
        ServiceName = each.key
      }
    }
  }

  metric_query {
    id = "reservado"
    metric {
      metric_name = "CpuReserved"
      namespace   = "ECS/ContainerInsights"
      period      = 60
      stat        = "Average"
      dimensions = {
        ClusterName = local.nome
        ServiceName = each.key
      }
    }
  }

  alarm_actions = [aws_sns_topic.aviso.arn]
  ok_actions    = [aws_sns_topic.aviso.arn]
}

resource "aws_cloudwatch_metric_alarm" "ecs_memoria_alta" {
  for_each = toset(local.apps_java)

  alarm_name          = "${local.nome}-${each.key}-memoria-alta"
  alarm_description   = "Memória do serviço ${each.key} acima de ${var.limiares.ecs_memoria_pct}%. Runbook: ${local.runbook_base}#ecs-saturacao"
  comparison_operator = "GreaterThanThreshold"
  evaluation_periods  = 5
  datapoints_to_alarm = 5
  threshold           = var.limiares.ecs_memoria_pct
  treat_missing_data  = "notBreaching"

  metric_query {
    id          = "memoria_pct"
    expression  = "100 * (utilizado / IF(reservado > 0, reservado, 1))"
    label       = "Memória (%)"
    return_data = true
  }

  metric_query {
    id = "utilizado"
    metric {
      metric_name = "MemoryUtilized"
      namespace   = "ECS/ContainerInsights"
      period      = 60
      stat        = "Average"
      dimensions = {
        ClusterName = local.nome
        ServiceName = each.key
      }
    }
  }

  metric_query {
    id = "reservado"
    metric {
      metric_name = "MemoryReserved"
      namespace   = "ECS/ContainerInsights"
      period      = 60
      stat        = "Average"
      dimensions = {
        ClusterName = local.nome
        ServiceName = each.key
      }
    }
  }

  alarm_actions = [aws_sns_topic.aviso.arn]
  ok_actions    = [aws_sns_topic.aviso.arn]
}

resource "aws_cloudwatch_metric_alarm" "logs_erros_pico" {
  for_each = toset(local.apps_java)

  alarm_name          = "${local.nome}-${each.key}-logs-erros-pico"
  alarm_description   = "Pico de logs ERROR (>= 10 em 5 min) em ${each.key}. Runbook: ${local.runbook_base}#logs-erros-pico"
  namespace           = local.namespace_logs
  metric_name         = "log_erros_${replace(each.key, "-", "_")}"
  statistic           = "Sum"
  period              = 300
  evaluation_periods  = 1
  datapoints_to_alarm = 1
  comparison_operator = "GreaterThanOrEqualToThreshold"
  threshold           = 10
  treat_missing_data  = "notBreaching"

  alarm_actions = [aws_sns_topic.aviso.arn]
  ok_actions    = [aws_sns_topic.aviso.arn]
}

resource "aws_cloudwatch_metric_alarm" "adot_erros_log" {
  alarm_name          = "${local.nome}-adot-erros-log"
  alarm_description   = "Erros ou drops nos logs do ADOT Collector (>= 5 em 5 min). Runbook: ${local.runbook_base}#adot-saude"
  namespace           = local.namespace_logs
  metric_name         = "adot_collector_erros"
  statistic           = "Sum"
  period              = 300
  evaluation_periods  = 1
  datapoints_to_alarm = 1
  comparison_operator = "GreaterThanOrEqualToThreshold"
  threshold           = 5
  treat_missing_data  = "notBreaching"

  alarm_actions = [aws_sns_topic.aviso.arn]
  ok_actions    = [aws_sns_topic.aviso.arn]
}

# ==============================================================================
# Dependências gerenciadas e borda (condicionais)
# ==============================================================================

resource "aws_cloudwatch_metric_alarm" "postgres_cpu_alta" {
  count = var.habilitar_alarmes_dados ? 1 : 0

  alarm_name          = "${local.nome}-postgres-cpu-alta"
  alarm_description   = "CPU do RDS PostgreSQL acima de ${var.limiares.postgres_cpu_pct}%. Runbook: ${local.runbook_base}#dados-postgres"
  namespace           = "AWS/RDS"
  metric_name         = "CPUUtilization"
  statistic           = "Average"
  period              = 60
  evaluation_periods  = 5
  datapoints_to_alarm = 3
  comparison_operator = "GreaterThanThreshold"
  threshold           = var.limiares.postgres_cpu_pct
  treat_missing_data  = "notBreaching"

  dimensions = {
    DBInstanceIdentifier = "${local.nome}-postgres"
  }

  alarm_actions = [aws_sns_topic.aviso.arn]
  ok_actions    = [aws_sns_topic.aviso.arn]
}

resource "aws_cloudwatch_metric_alarm" "postgres_disco_baixo" {
  count = var.habilitar_alarmes_dados ? 1 : 0

  alarm_name          = "${local.nome}-postgres-disco-baixo"
  alarm_description   = "Espaço livre no RDS PostgreSQL abaixo de ${var.limiares.postgres_espaco_livre_bytes} bytes. Runbook: ${local.runbook_base}#dados-postgres"
  namespace           = "AWS/RDS"
  metric_name         = "FreeStorageSpace"
  statistic           = "Minimum"
  period              = 300
  evaluation_periods  = 2
  datapoints_to_alarm = 2
  comparison_operator = "LessThanThreshold"
  threshold           = var.limiares.postgres_espaco_livre_bytes
  treat_missing_data  = "notBreaching"

  dimensions = {
    DBInstanceIdentifier = "${local.nome}-postgres"
  }

  alarm_actions = [aws_sns_topic.critico.arn]
  ok_actions    = [aws_sns_topic.critico.arn]
}

resource "aws_cloudwatch_metric_alarm" "documentdb_cpu_alta" {
  count = var.habilitar_alarmes_dados ? 1 : 0

  alarm_name          = "${local.nome}-documentdb-cpu-alta"
  alarm_description   = "CPU do DocumentDB acima de 80%. Runbook: ${local.runbook_base}#dados-documentdb"
  namespace           = "AWS/DocDB"
  metric_name         = "CPUUtilization"
  statistic           = "Average"
  period              = 60
  evaluation_periods  = 5
  datapoints_to_alarm = 3
  comparison_operator = "GreaterThanThreshold"
  threshold           = 80
  treat_missing_data  = "notBreaching"

  dimensions = {
    DBClusterIdentifier = "${local.nome}-documentdb"
  }

  alarm_actions = [aws_sns_topic.aviso.arn]
  ok_actions    = [aws_sns_topic.aviso.arn]
}

resource "aws_cloudwatch_metric_alarm" "rabbitmq_fila_alta" {
  count = var.habilitar_alarmes_dados ? 1 : 0

  alarm_name          = "${local.nome}-rabbitmq-fila-alta"
  alarm_description   = "Mensagens prontas no RabbitMQ acima de ${var.limiares.rabbitmq_fila_pronta}. Runbook: ${local.runbook_base}#dados-rabbitmq"
  namespace           = "AWS/AmazonMQ"
  metric_name         = "MessageReadyCount"
  statistic           = "Maximum"
  period              = 60
  evaluation_periods  = 5
  datapoints_to_alarm = 3
  comparison_operator = "GreaterThanThreshold"
  threshold           = var.limiares.rabbitmq_fila_pronta
  treat_missing_data  = "notBreaching"

  dimensions = {
    Broker = "${local.nome}-rabbitmq"
  }

  alarm_actions = [aws_sns_topic.aviso.arn]
  ok_actions    = [aws_sns_topic.aviso.arn]
}

resource "aws_cloudwatch_metric_alarm" "rabbitmq_memoria_alta" {
  count = var.habilitar_alarmes_dados ? 1 : 0

  alarm_name          = "${local.nome}-rabbitmq-memoria-alta"
  alarm_description   = "Memória do Amazon MQ RabbitMQ acima de ${var.limiares.rabbitmq_memoria_pct}%. Runbook: ${local.runbook_base}#dados-rabbitmq"
  comparison_operator = "GreaterThanThreshold"
  evaluation_periods  = 3
  datapoints_to_alarm = 3
  threshold           = var.limiares.rabbitmq_memoria_pct
  treat_missing_data  = "notBreaching"

  metric_query {
    id          = "memoria_pct"
    expression  = "100 * (usada / IF(limite > 0, limite, 1))"
    label       = "Memória RabbitMQ (%)"
    return_data = true
  }

  metric_query {
    id = "usada"
    metric {
      metric_name = "RabbitMQMemUsed"
      namespace   = "AWS/AmazonMQ"
      period      = 60
      stat        = "Maximum"
      dimensions = {
        Broker = "${local.nome}-rabbitmq"
      }
    }
  }

  metric_query {
    id = "limite"
    metric {
      metric_name = "RabbitMQMemLimit"
      namespace   = "AWS/AmazonMQ"
      period      = 60
      stat        = "Minimum"
      dimensions = {
        Broker = "${local.nome}-rabbitmq"
      }
    }
  }

  alarm_actions = [aws_sns_topic.critico.arn]
  ok_actions    = [aws_sns_topic.critico.arn]
}

resource "aws_cloudwatch_metric_alarm" "redis_memoria_alta" {
  count = var.habilitar_alarmes_dados && var.habilitar_alarmes_redis ? 1 : 0

  alarm_name          = "${local.nome}-redis-memoria-alta"
  alarm_description   = "Memória do ElastiCache Redis acima de ${var.limiares.redis_memoria_pct}%. Runbook: ${local.runbook_base}#dados-redis"
  namespace           = "AWS/ElastiCache"
  metric_name         = "DatabaseMemoryUsagePercentage"
  statistic           = "Maximum"
  period              = 60
  evaluation_periods  = 5
  datapoints_to_alarm = 3
  comparison_operator = "GreaterThanThreshold"
  threshold           = var.limiares.redis_memoria_pct
  treat_missing_data  = "notBreaching"

  dimensions = {
    ReplicationGroupId = "${local.nome}-redis"
  }

  alarm_actions = [aws_sns_topic.aviso.arn]
  ok_actions    = [aws_sns_topic.aviso.arn]
}

resource "aws_cloudwatch_metric_alarm" "apigw_5xx" {
  count = var.api_gateway_id != "" ? 1 : 0

  alarm_name          = "${local.nome}-apigw-5xx"
  alarm_description   = "Taxa de erro 5XX no API Gateway acima de ${var.limiares.erro_5xx_pct}%. Runbook: ${local.runbook_base}#api-erro-5xx"
  comparison_operator = "GreaterThanThreshold"
  evaluation_periods  = 3
  datapoints_to_alarm = 3
  threshold           = var.limiares.erro_5xx_pct
  treat_missing_data  = "notBreaching"

  metric_query {
    id          = "taxa_erro"
    expression  = "100 * (FILL(erros, 0) / IF(total > 0, total, 1))"
    label       = "Taxa 5XX API Gateway (%)"
    return_data = true
  }

  metric_query {
    id = "erros"
    metric {
      metric_name = "5xx"
      namespace   = "AWS/ApiGateway"
      period      = 60
      stat        = "Sum"
      dimensions = {
        ApiId = var.api_gateway_id
      }
    }
  }

  metric_query {
    id = "total"
    metric {
      metric_name = "Count"
      namespace   = "AWS/ApiGateway"
      period      = 60
      stat        = "Sum"
      dimensions = {
        ApiId = var.api_gateway_id
      }
    }
  }

  alarm_actions = [aws_sns_topic.critico.arn]
  ok_actions    = [aws_sns_topic.critico.arn]
}

resource "aws_cloudwatch_metric_alarm" "alb_5xx" {
  count = var.alb_arn_suffix != "" ? 1 : 0

  alarm_name          = "${local.nome}-alb-5xx"
  alarm_description   = "Erros 5XX no ALB (ELB + Target) acima de 5 em 1 min. Runbook: ${local.runbook_base}#api-erro-5xx"
  comparison_operator = "GreaterThanThreshold"
  evaluation_periods  = 3
  datapoints_to_alarm = 3
  threshold           = 5
  treat_missing_data  = "notBreaching"

  metric_query {
    id          = "total_5xx"
    expression  = "FILL(elb, 0) + FILL(target, 0)"
    label       = "5XX ALB + Target"
    return_data = true
  }

  metric_query {
    id = "elb"
    metric {
      metric_name = "HTTPCode_ELB_5XX_Count"
      namespace   = "AWS/ApplicationELB"
      period      = 60
      stat        = "Sum"
      dimensions = {
        LoadBalancer = var.alb_arn_suffix
      }
    }
  }

  metric_query {
    id = "target"
    metric {
      metric_name = "HTTPCode_Target_5XX_Count"
      namespace   = "AWS/ApplicationELB"
      period      = 60
      stat        = "Sum"
      dimensions = {
        LoadBalancer = var.alb_arn_suffix
      }
    }
  }

  alarm_actions = [aws_sns_topic.critico.arn]
  ok_actions    = [aws_sns_topic.critico.arn]
}
