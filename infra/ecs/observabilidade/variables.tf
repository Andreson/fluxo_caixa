variable "namespace_metricas" {
  description = "Namespace do CloudWatch Metrics para as métricas exportadas via EMF."
  type        = string
  default     = "FluxoCaixa/Aplicacao"
}

variable "imagem_adot" {
  description = "Imagem ARM64 do ADOT Collector. Em produção, fixe uma tag específica (ex.: :v0.50.0)."
  type        = string
  default     = "public.ecr.aws/aws-observability/aws-otel-collector:latest"
}

variable "intervalo_coleta" {
  description = "Intervalo de scrape do Prometheus nos endpoints /actuator/prometheus."
  type        = string
  default     = "30s"

  validation {
    condition     = can(regex("^[0-9]+s$", var.intervalo_coleta))
    error_message = "Informe o intervalo em segundos (ex.: 15s, 30s, 60s)."
  }
}

variable "retencao_logs_dias" {
  description = "Dias de retenção dos logs do coletor e dos eventos EMF no CloudWatch."
  type        = number
  default     = 30
}

variable "emails_alerta_critico" {
  description = "Endereços de e-mail inscritos no tópico SNS de alertas críticos (P1)."
  type        = list(string)
  default     = []
}

variable "emails_alerta_aviso" {
  description = "Endereços de e-mail inscritos no tópico SNS de alertas de aviso (P2)."
  type        = list(string)
  default     = []
}

variable "webhook_alerta_critico" {
  description = "Endpoint HTTPS opcional (ex.: Chatbot/PagerDuty/Opsgenie) para alertas P1."
  type        = string
  default     = ""

  validation {
    condition     = var.webhook_alerta_critico == "" || startswith(var.webhook_alerta_critico, "https://")
    error_message = "O webhook de alerta crítico deve estar vazio ou iniciar com https://."
  }
}

variable "habilitar_alarmes_dados" {
  description = "Habilita alarmes e widgets para RDS PostgreSQL, DocumentDB e Amazon MQ RabbitMQ."
  type        = bool
  default     = true
}

variable "habilitar_alarmes_redis" {
  description = "Habilita alarmes e widgets para ElastiCache Redis quando habilitar_alarmes_dados = true."
  type        = bool
  default     = true
}

variable "api_gateway_id" {
  description = "ID opcional do HTTP API (infra/ecs/api-gateway) para alarmes 5XX e widgets executivos."
  type        = string
  default     = ""
}

variable "alb_arn_suffix" {
  description = "Sufixo opcional do ALB (app/<nome>/<id>) para alarmes 5XX e widgets executivos."
  type        = string
  default     = ""
}

variable "limiares" {
  description = "Limiares dos alarmes CloudWatch (SLOs e sinais de saturação)."
  type = object({
    erro_5xx_pct                 = optional(number, 1.0)
    core_api_latencia_media_s    = optional(number, 0.5)
    reports_api_latencia_media_s = optional(number, 1.0)
    outbox_espera_max_s          = optional(number, 30)
    outbox_pendentes_aviso       = optional(number, 500)
    outbox_cdc_retido_bytes      = optional(number, 536870912)
    consolidacao_atraso_max_s    = optional(number, 30)
    ecs_cpu_pct                  = optional(number, 85)
    ecs_memoria_pct              = optional(number, 85)
    postgres_cpu_pct             = optional(number, 80)
    postgres_espaco_livre_bytes  = optional(number, 5368709120)
    rabbitmq_fila_pronta         = optional(number, 1000)
    rabbitmq_memoria_pct         = optional(number, 80)
    redis_memoria_pct            = optional(number, 85)
  })
  default = {}
}
