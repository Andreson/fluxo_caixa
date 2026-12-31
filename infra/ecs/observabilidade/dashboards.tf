locals {
  regiao = local.plataforma.regiao

  alarmes_executivo = concat(
    [
      aws_cloudwatch_composite_alarm.apis_indisponiveis.arn,
      aws_cloudwatch_composite_alarm.pipeline_cqrs_degradado.arn,
      aws_cloudwatch_metric_alarm.ecs_sem_tarefas["adot-collector"].arn,
    ],
    aws_cloudwatch_metric_alarm.apigw_5xx[*].arn,
    aws_cloudwatch_metric_alarm.alb_5xx[*].arn,
  )

  widgets_executivo_base = [
    {
      type   = "alarm"
      x      = 0
      y      = 0
      width  = 24
      height = 3
      properties = {
        title  = "Status dos Alarmes Críticos (P1)"
        alarms = local.alarmes_executivo
      }
    },
    {
      type   = "metric"
      x      = 0
      y      = 3
      width  = 12
      height = 6
      properties = {
        title   = "Requisições HTTP por Serviço"
        region  = local.regiao
        view    = "timeSeries"
        stacked = false
        period  = 60
        stat    = "Sum"
        metrics = [
          [var.namespace_metricas, "http_server_requests_seconds_count", "application", "core-api", { label = "core-api" }],
          [var.namespace_metricas, "http_server_requests_seconds_count", "application", "reports-api", { label = "reports-api" }],
        ]
      }
    },
    {
      type   = "metric"
      x      = 12
      y      = 3
      width  = 12
      height = 6
      properties = {
        title   = "Taxa de Erro HTTP 5xx (%)"
        region  = local.regiao
        view    = "timeSeries"
        stacked = false
        period  = 60
        metrics = [
          [var.namespace_metricas, "http_server_requests_seconds_count", "application", "core-api", "outcome", "SERVER_ERROR", { id = "core_err", visible = false, stat = "Sum" }],
          [var.namespace_metricas, "http_server_requests_seconds_count", "application", "core-api", { id = "core_tot", visible = false, stat = "Sum" }],
          [{ expression = "100 * (FILL(core_err, 0) / IF(core_tot > 0, core_tot, 1))", label = "core-api 5xx (%)", id = "core_pct" }],
          [var.namespace_metricas, "http_server_requests_seconds_count", "application", "reports-api", "outcome", "SERVER_ERROR", { id = "rep_err", visible = false, stat = "Sum" }],
          [var.namespace_metricas, "http_server_requests_seconds_count", "application", "reports-api", { id = "rep_tot", visible = false, stat = "Sum" }],
          [{ expression = "100 * (FILL(rep_err, 0) / IF(rep_tot > 0, rep_tot, 1))", label = "reports-api 5xx (%)", id = "rep_pct" }],
        ]
      }
    },
    {
      type   = "metric"
      x      = 0
      y      = 9
      width  = 12
      height = 6
      properties = {
        title   = "Latência Média HTTP (s)"
        region  = local.regiao
        view    = "timeSeries"
        stacked = false
        period  = 60
        metrics = [
          [var.namespace_metricas, "http_server_requests_seconds_sum", "application", "core-api", { id = "core_sum", visible = false, stat = "Sum" }],
          [var.namespace_metricas, "http_server_requests_seconds_count", "application", "core-api", { id = "core_cnt", visible = false, stat = "Sum" }],
          [{ expression = "FILL(core_sum, 0) / IF(core_cnt > 0, core_cnt, 1)", label = "core-api média (s)", id = "core_avg" }],
          [var.namespace_metricas, "http_server_requests_seconds_sum", "application", "reports-api", { id = "rep_sum", visible = false, stat = "Sum" }],
          [var.namespace_metricas, "http_server_requests_seconds_count", "application", "reports-api", { id = "rep_cnt", visible = false, stat = "Sum" }],
          [{ expression = "FILL(rep_sum, 0) / IF(rep_cnt > 0, rep_cnt, 1)", label = "reports-api média (s)", id = "rep_avg" }],
        ]
      }
    },
    {
      type   = "metric"
      x      = 12
      y      = 9
      width  = 12
      height = 6
      properties = {
        title   = "Latência Máxima HTTP (s)"
        region  = local.regiao
        view    = "timeSeries"
        stacked = false
        period  = 60
        stat    = "Maximum"
        metrics = [
          [var.namespace_metricas, "http_server_requests_seconds_max", "application", "core-api", { label = "core-api max (s)" }],
          [var.namespace_metricas, "http_server_requests_seconds_max", "application", "reports-api", { label = "reports-api max (s)" }],
        ]
      }
    },
    {
      type   = "metric"
      x      = 0
      y      = 15
      width  = 12
      height = 6
      properties = {
        title   = "Lançamentos e Estornos (Negócio)"
        region  = local.regiao
        view    = "timeSeries"
        stacked = false
        period  = 60
        stat    = "Sum"
        metrics = [
          [var.namespace_metricas, "lancamentos_registrados_total", "application", "core-api", "tipo", "ENTRADA", "idempotente", "false", { label = "Entradas" }],
          [var.namespace_metricas, "lancamentos_registrados_total", "application", "core-api", "tipo", "SAIDA", "idempotente", "false", { label = "Saídas" }],
          [var.namespace_metricas, "lancamentos_estornados_total", "application", "core-api", "idempotente", "false", { label = "Estornos" }],
        ]
      }
    },
    {
      type   = "metric"
      x      = 12
      y      = 15
      width  = 6
      height = 6
      properties = {
        title   = "Cache de Relatórios"
        region  = local.regiao
        view    = "timeSeries"
        stacked = false
        period  = 60
        stat    = "Sum"
        metrics = [
          [var.namespace_metricas, "relatorio_cache_total", "application", "reports-api", "resultado", "hit", { label = "Hit" }],
          [var.namespace_metricas, "relatorio_cache_total", "application", "reports-api", "resultado", "miss", { label = "Miss" }],
          [var.namespace_metricas, "relatorio_cache_total", "application", "reports-api", "resultado", "erro_leitura", { label = "Erro leitura" }],
        ]
      }
    },
    {
      type   = "metric"
      x      = 18
      y      = 15
      width  = 6
      height = 6
      properties = {
        title   = "Exportações de Relatórios"
        region  = local.regiao
        view    = "timeSeries"
        stacked = false
        period  = 300
        stat    = "Sum"
        metrics = [
          [var.namespace_metricas, "exportacoes_solicitadas_total", "application", "reports-api", { label = "Solicitadas" }],
          [var.namespace_metricas, "exportacoes_processadas_total", "application", "reports-api", "resultado", "concluida", { label = "Concluídas" }],
          [var.namespace_metricas, "exportacoes_processadas_total", "application", "reports-api", "resultado", "falha", { label = "Falhas" }],
          [var.namespace_metricas, "exportacoes_processadas_total", "application", "reports-api", "resultado", "abandonada", { label = "Abandonadas" }],
        ]
      }
    },
  ]

  widgets_apigw = var.api_gateway_id != "" ? [
    {
      type   = "metric"
      x      = 0
      y      = 21
      width  = 12
      height = 6
      properties = {
        title   = "API Gateway — Volume e Erros"
        region  = local.regiao
        view    = "timeSeries"
        stacked = false
        period  = 60
        stat    = "Sum"
        metrics = [
          ["AWS/ApiGateway", "Count", "ApiId", var.api_gateway_id, { label = "Requisições" }],
          ["AWS/ApiGateway", "4xx", "ApiId", var.api_gateway_id, { label = "4xx" }],
          ["AWS/ApiGateway", "5xx", "ApiId", var.api_gateway_id, { label = "5xx" }],
          ["AWS/ApiGateway", "Latency", "ApiId", var.api_gateway_id, { label = "Latência (ms)", stat = "Average" }],
        ]
      }
    },
  ] : []

  widgets_alb = var.alb_arn_suffix != "" ? [
    {
      type   = "metric"
      x      = 12
      y      = 21
      width  = 12
      height = 6
      properties = {
        title   = "ALB — Volume, Erros 5XX e Tempo de Resposta"
        region  = local.regiao
        view    = "timeSeries"
        stacked = false
        period  = 60
        stat    = "Sum"
        metrics = [
          ["AWS/ApplicationELB", "RequestCount", "LoadBalancer", var.alb_arn_suffix, { label = "Requisições" }],
          ["AWS/ApplicationELB", "HTTPCode_ELB_5XX_Count", "LoadBalancer", var.alb_arn_suffix, { label = "ELB 5XX" }],
          ["AWS/ApplicationELB", "HTTPCode_Target_5XX_Count", "LoadBalancer", var.alb_arn_suffix, { label = "Target 5XX" }],
          ["AWS/ApplicationELB", "TargetResponseTime", "LoadBalancer", var.alb_arn_suffix, { label = "Target Time (s)", stat = "Average" }],
        ]
      }
    },
  ] : []

  widgets_cqrs_base = [
    {
      type   = "metric"
      x      = 0
      y      = 0
      width  = 12
      height = 6
      properties = {
        title   = "Outbox — Pendentes, Espera e Falhos"
        region  = local.regiao
        view    = "timeSeries"
        stacked = false
        period  = 60
        stat    = "Maximum"
        metrics = [
          [var.namespace_metricas, "outbox_pendentes", "application", "producer-outbox-relay", { label = "Pendentes" }],
          [var.namespace_metricas, "outbox_espera_seconds", "application", "producer-outbox-relay", { label = "Espera (s)" }],
          [var.namespace_metricas, "outbox_falhos", "application", "producer-outbox-relay", { label = "Falhos" }],
        ]
      }
    },
    {
      type   = "metric"
      x      = 12
      y      = 0
      width  = 12
      height = 6
      properties = {
        title   = "Outbox — Publicação, Retentativas e Duração do Lote"
        region  = local.regiao
        view    = "timeSeries"
        stacked = false
        period  = 60
        metrics = [
          [var.namespace_metricas, "outbox_publicados_total", "application", "producer-outbox-relay", { label = "Publicados", stat = "Sum" }],
          [var.namespace_metricas, "outbox_retentativas_total", "application", "producer-outbox-relay", { label = "Retentativas", stat = "Sum" }],
          [var.namespace_metricas, "outbox_lote_duracao_seconds_max", "application", "producer-outbox-relay", { label = "Duração lote max (s)", stat = "Maximum" }],
        ]
      }
    },
    {
      type   = "metric"
      x      = 0
      y      = 6
      width  = 12
      height = 6
      properties = {
        title   = "Outbox CDC — Atraso e WAL Retido (bytes)"
        region  = local.regiao
        view    = "timeSeries"
        stacked = false
        period  = 60
        stat    = "Maximum"
        metrics = [
          [var.namespace_metricas, "outbox_cdc_atraso_bytes", "application", "producer-outbox-relay", { label = "Atraso CDC (bytes)" }],
          [var.namespace_metricas, "outbox_cdc_retido_bytes", "application", "producer-outbox-relay", { label = "WAL retido (bytes)" }],
        ]
      }
    },
    {
      type   = "metric"
      x      = 12
      y      = 6
      width  = 12
      height = 6
      properties = {
        title   = "Consolidação — Atraso e Duração Máxima (s)"
        region  = local.regiao
        view    = "timeSeries"
        stacked = false
        period  = 60
        stat    = "Maximum"
        metrics = [
          [var.namespace_metricas, "consolidacao_atraso_seconds_max", "application", "consumer-consolidation-data", { label = "Atraso max (s)" }],
          [var.namespace_metricas, "consolidacao_duracao_seconds_max", "application", "consumer-consolidation-data", { label = "Duração max (s)" }],
        ]
      }
    },
    {
      type   = "metric"
      x      = 0
      y      = 12
      width  = 24
      height = 6
      properties = {
        title   = "Consolidação — Processados, Retentativas e DLQ"
        region  = local.regiao
        view    = "timeSeries"
        stacked = false
        period  = 60
        stat    = "Sum"
        metrics = [
          [var.namespace_metricas, "consolidacao_processados_total", "application", "consumer-consolidation-data", "resultado", "aplicado", { label = "Aplicados" }],
          [var.namespace_metricas, "consolidacao_processados_total", "application", "consumer-consolidation-data", "resultado", "duplicado", { label = "Duplicados" }],
          [var.namespace_metricas, "consolidacao_retentativas_total", "application", "consumer-consolidation-data", "motivo", "banco_indisponivel", { label = "Retentativa banco" }],
          [var.namespace_metricas, "consolidacao_retentativas_total", "application", "consumer-consolidation-data", "motivo", "erro_processamento", { label = "Retentativa erro" }],
          [var.namespace_metricas, "consolidacao_dlq_total", "application", "consumer-consolidation-data", { label = "DLQ" }],
        ]
      }
    },
  ]

  widgets_dados = var.habilitar_alarmes_dados ? [
    {
      type   = "metric"
      x      = 0
      y      = 18
      width  = 8
      height = 6
      properties = {
        title   = "RDS PostgreSQL"
        region  = local.regiao
        view    = "timeSeries"
        stacked = false
        period  = 60
        metrics = [
          ["AWS/RDS", "CPUUtilization", "DBInstanceIdentifier", "${local.nome}-postgres", { label = "CPU (%)", stat = "Average" }],
          ["AWS/RDS", "DatabaseConnections", "DBInstanceIdentifier", "${local.nome}-postgres", { label = "Conexões", stat = "Maximum" }],
          ["AWS/RDS", "FreeStorageSpace", "DBInstanceIdentifier", "${local.nome}-postgres", { label = "Espaço livre (bytes)", stat = "Minimum" }],
          ["AWS/RDS", "OldestReplicationSlotLag", "DBInstanceIdentifier", "${local.nome}-postgres", { label = "Lag slot (bytes)", stat = "Maximum" }],
        ]
      }
    },
    {
      type   = "metric"
      x      = 8
      y      = 18
      width  = 8
      height = 6
      properties = {
        title   = "DocumentDB"
        region  = local.regiao
        view    = "timeSeries"
        stacked = false
        period  = 60
        metrics = [
          ["AWS/DocDB", "CPUUtilization", "DBClusterIdentifier", "${local.nome}-documentdb", { label = "CPU (%)", stat = "Average" }],
          ["AWS/DocDB", "DatabaseConnections", "DBClusterIdentifier", "${local.nome}-documentdb", { label = "Conexões", stat = "Maximum" }],
          ["AWS/DocDB", "BufferCacheHitRatio", "DBClusterIdentifier", "${local.nome}-documentdb", { label = "Buffer Hit (%)", stat = "Average" }],
        ]
      }
    },
    {
      type   = "metric"
      x      = 16
      y      = 18
      width  = 8
      height = 6
      properties = {
        title   = "Amazon MQ RabbitMQ"
        region  = local.regiao
        view    = "timeSeries"
        stacked = false
        period  = 60
        metrics = [
          ["AWS/AmazonMQ", "MessageReadyCount", "Broker", "${local.nome}-rabbitmq", { label = "Prontas", stat = "Maximum" }],
          ["AWS/AmazonMQ", "MessageUnacknowledgedCount", "Broker", "${local.nome}-rabbitmq", { label = "Sem ACK", stat = "Maximum" }],
          ["AWS/AmazonMQ", "ConsumerCount", "Broker", "${local.nome}-rabbitmq", { label = "Consumidores", stat = "Minimum" }],
          ["AWS/AmazonMQ", "RabbitMQMemUsed", "Broker", "${local.nome}-rabbitmq", { label = "Mem usada", stat = "Maximum" }],
          ["AWS/AmazonMQ", "RabbitMQMemLimit", "Broker", "${local.nome}-rabbitmq", { label = "Mem limite", stat = "Minimum" }],
        ]
      }
    },
  ] : []

  widgets_redis = var.habilitar_alarmes_dados && var.habilitar_alarmes_redis ? [
    {
      type   = "metric"
      x      = 0
      y      = 24
      width  = 12
      height = 6
      properties = {
        title   = "ElastiCache Redis"
        region  = local.regiao
        view    = "timeSeries"
        stacked = false
        period  = 60
        metrics = [
          ["AWS/ElastiCache", "DatabaseMemoryUsagePercentage", "ReplicationGroupId", "${local.nome}-redis", { label = "Memória (%)", stat = "Maximum" }],
          ["AWS/ElastiCache", "CacheHits", "ReplicationGroupId", "${local.nome}-redis", { label = "Hits", stat = "Sum" }],
          ["AWS/ElastiCache", "CacheMisses", "ReplicationGroupId", "${local.nome}-redis", { label = "Misses", stat = "Sum" }],
        ]
      }
    },
  ] : []
}

resource "aws_cloudwatch_dashboard" "executivo" {
  dashboard_name = "${local.nome}-01-executivo-slos"
  dashboard_body = jsonencode({
    widgets = concat(local.widgets_executivo_base, local.widgets_apigw, local.widgets_alb)
  })
}

resource "aws_cloudwatch_dashboard" "pipeline_cqrs" {
  dashboard_name = "${local.nome}-02-pipeline-cqrs-e-dados"
  dashboard_body = jsonencode({
    widgets = concat(local.widgets_cqrs_base, local.widgets_dados, local.widgets_redis)
  })
}

resource "aws_cloudwatch_dashboard" "infraestrutura" {
  dashboard_name = "${local.nome}-03-infraestrutura-ecs-e-adot"
  dashboard_body = jsonencode({
    widgets = [
      {
        type   = "metric"
        x      = 0
        y      = 0
        width  = 8
        height = 6
        properties = {
          title   = "ECS — Tarefas em Execução"
          region  = local.regiao
          view    = "timeSeries"
          stacked = false
          period  = 60
          stat    = "Minimum"
          metrics = [
            for svc in ["core-api", "producer-outbox-relay", "consumer-consolidation-data", "reports-api", "adot-collector"] :
            ["ECS/ContainerInsights", "RunningTaskCount", "ClusterName", local.nome, "ServiceName", svc, { label = "${svc} (running)" }]
          ]
        }
      },
      {
        type   = "metric"
        x      = 8
        y      = 0
        width  = 8
        height = 6
        properties = {
          title   = "ECS — CPU Utilizada vs Reservada"
          region  = local.regiao
          view    = "timeSeries"
          stacked = false
          period  = 60
          stat    = "Average"
          metrics = concat([
            for svc in ["core-api", "producer-outbox-relay", "consumer-consolidation-data", "reports-api", "adot-collector"] : [
              ["ECS/ContainerInsights", "CpuUtilized", "ClusterName", local.nome, "ServiceName", svc, { label = "${svc} used" }],
              ["ECS/ContainerInsights", "CpuReserved", "ClusterName", local.nome, "ServiceName", svc, { label = "${svc} reserved" }],
            ]
          ]...)
        }
      },
      {
        type   = "metric"
        x      = 16
        y      = 0
        width  = 8
        height = 6
        properties = {
          title   = "ECS — Memória Utilizada vs Reservada"
          region  = local.regiao
          view    = "timeSeries"
          stacked = false
          period  = 60
          stat    = "Average"
          metrics = concat([
            for svc in ["core-api", "producer-outbox-relay", "consumer-consolidation-data", "reports-api", "adot-collector"] : [
              ["ECS/ContainerInsights", "MemoryUtilized", "ClusterName", local.nome, "ServiceName", svc, { label = "${svc} used" }],
              ["ECS/ContainerInsights", "MemoryReserved", "ClusterName", local.nome, "ServiceName", svc, { label = "${svc} reserved" }],
            ]
          ]...)
        }
      },
      {
        type   = "metric"
        x      = 0
        y      = 6
        width  = 12
        height = 6
        properties = {
          title   = "JVM — Heap Usado e Máximo (bytes)"
          region  = local.regiao
          view    = "timeSeries"
          stacked = false
          period  = 60
          stat    = "Average"
          metrics = concat([
            for app in local.apps_java : [
              [var.namespace_metricas, "jvm_memory_used_bytes", "application", app, "area", "heap", { label = "${app} used" }],
              [var.namespace_metricas, "jvm_memory_max_bytes", "application", app, "area", "heap", { label = "${app} max" }],
            ]
          ]...)
        }
      },
      {
        type   = "metric"
        x      = 12
        y      = 6
        width  = 12
        height = 6
        properties = {
          title   = "JVM — GC Pause Max (s), Threads e CPU Processo"
          region  = local.regiao
          view    = "timeSeries"
          stacked = false
          period  = 60
          metrics = concat([
            for app in local.apps_java : [
              [var.namespace_metricas, "jvm_gc_pause_seconds_max", "application", app, { label = "${app} gc max (s)", stat = "Maximum" }],
              [var.namespace_metricas, "jvm_threads_live_threads", "application", app, { label = "${app} threads", stat = "Average" }],
              [var.namespace_metricas, "process_cpu_usage", "application", app, { label = "${app} proc cpu", stat = "Average" }],
            ]
          ]...)
        }
      },
      {
        type   = "metric"
        x      = 0
        y      = 12
        width  = 12
        height = 6
        properties = {
          title   = "HikariCP — Conexões Ativas, Pendentes e Máximas"
          region  = local.regiao
          view    = "timeSeries"
          stacked = false
          period  = 60
          stat    = "Maximum"
          metrics = concat([
            for app in ["core-api", "producer-outbox-relay"] : [
              [var.namespace_metricas, "hikaricp_connections_active", "application", app, { label = "${app} active" }],
              [var.namespace_metricas, "hikaricp_connections_pending", "application", app, { label = "${app} pending" }],
              [var.namespace_metricas, "hikaricp_connections_max", "application", app, { label = "${app} max" }],
            ]
          ]...)
        }
      },
      {
        type   = "metric"
        x      = 12
        y      = 12
        width  = 12
        height = 6
        properties = {
          title   = "Erros em Logs (Metric Filters)"
          region  = local.regiao
          view    = "timeSeries"
          stacked = false
          period  = 300
          stat    = "Sum"
          metrics = concat(
            [
              for app in local.apps_java :
              [local.namespace_logs, "log_erros_${replace(app, "-", "_")}", { label = app }]
            ],
            [[local.namespace_logs, "adot_collector_erros", { label = "adot-collector" }]],
          )
        }
      },
      {
        type   = "log"
        x      = 0
        y      = 18
        width  = 24
        height = 6
        properties = {
          title  = "Últimos Logs ERROR (4 apps Java)"
          region = local.regiao
          query  = "SOURCE '${join("' | SOURCE '", values(local.log_groups_java))}' | fields @timestamp, service.name, log.level, correlation_id, trace_id, log.logger, message | filter log.level = 'ERROR' | sort @timestamp desc | limit 50"
          view   = "table"
        }
      },
    ]
  })
}
