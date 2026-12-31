locals {
  apps_java       = ["core-api", "producer-outbox-relay", "consumer-consolidation-data", "reports-api"]
  log_groups_java = { for app in local.apps_java : app => "/ecs/${local.nome}/${app}" }
  namespace_logs  = "${var.namespace_metricas}/Logs"
}

resource "aws_cloudwatch_log_metric_filter" "erros_log" {
  for_each = local.log_groups_java

  name           = "${local.nome}-erros-log-${each.key}"
  log_group_name = each.value
  pattern        = "{ $.log.level = \"ERROR\" }"

  metric_transformation {
    name          = "log_erros_${replace(each.key, "-", "_")}"
    namespace     = local.namespace_logs
    value         = "1"
    default_value = "0"
    unit          = "Count"
  }
}

resource "aws_cloudwatch_log_metric_filter" "adot_erros" {
  name           = "${local.nome}-erros-log-adot-collector"
  log_group_name = aws_cloudwatch_log_group.adot.name
  pattern        = "?error ?ERROR ?failed ?\"dropping data\""

  metric_transformation {
    name          = "adot_collector_erros"
    namespace     = local.namespace_logs
    value         = "1"
    default_value = "0"
    unit          = "Count"
  }
}

resource "aws_cloudwatch_query_definition" "rastrear_trace" {
  name            = "${local.nome}/01-rastrear-por-trace-id"
  log_group_names = values(local.log_groups_java)
  query_string    = <<-EOT
    fields @timestamp, service.name, log.level, correlation_id, trace_id, span_id, log.logger, message
    | filter trace_id = "SUBSTITUA_PELO_TRACE_ID"
    | sort @timestamp asc
    | limit 200
  EOT
}

resource "aws_cloudwatch_query_definition" "erros_por_servico" {
  name            = "${local.nome}/02-erros-recentes-por-servico"
  log_group_names = values(local.log_groups_java)
  query_string    = <<-EOT
    filter log.level = "ERROR"
    | stats count() as total by service.name, log.logger, error.type
    | sort total desc
    | limit 50
  EOT
}

resource "aws_cloudwatch_query_definition" "falhas_cqrs" {
  name = "${local.nome}/03-falhas-pipeline-cqrs-outbox-dlq"
  log_group_names = [
    local.log_groups_java["producer-outbox-relay"],
    local.log_groups_java["consumer-consolidation-data"],
  ]
  query_string = <<-EOT
    fields @timestamp, service.name, log.level, trace_id, correlation_id, message
    | filter log.level in ["WARN", "ERROR"]
    | sort @timestamp desc
    | limit 100
  EOT
}

resource "aws_cloudwatch_query_definition" "exportacoes_e_cache" {
  name            = "${local.nome}/04-exportacoes-falhas-e-cache-reports"
  log_group_names = [local.log_groups_java["reports-api"]]
  query_string    = <<-EOT
    fields @timestamp, log.level, trace_id, correlation_id, log.logger, message
    | filter log.level in ["WARN", "ERROR"] or message like /Exportação|Cache ignorado/
    | sort @timestamp desc
    | limit 100
  EOT
}

resource "aws_cloudwatch_query_definition" "saude_adot" {
  name            = "${local.nome}/05-saude-adot-collector"
  log_group_names = [aws_cloudwatch_log_group.adot.name]
  query_string    = <<-EOT
    fields @timestamp, @message
    | filter @message like /error|ERROR|warn|WARN|failed|dropping data/
    | sort @timestamp desc
    | limit 100
  EOT
}
