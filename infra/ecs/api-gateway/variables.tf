variable "origens_cors" {
  description = "Origens autorizadas no CORS do API Gateway. Se vazio, usa https://<dominio> da plataforma."
  type        = list(string)
  default     = []
}

variable "jwt_emissor" {
  description = "Emissor OIDC (Cognito ou Keycloak) para validar JWT também na borda do API Gateway. Nulo deixa a validação somente nas APIs Java."
  type        = string
  default     = null
}

variable "jwt_audiencias" {
  description = "Audiências aceitas pelo authorizer JWT (ex.: [frontend_client_id] no Cognito ou [\"fluxo-caixa-api\"] no Keycloak)."
  type        = list(string)
  default     = []
}

variable "expor_swagger" {
  description = "Se true, adiciona as 6 rotas públicas do OpenAPI e Swagger UI das duas APIs."
  type        = bool
  default     = false
}

variable "dominio_api" {
  description = "Domínio customizado opcional para o API Gateway (ex.: api.suaempresa.com.br)."
  type        = string
  default     = null
}

variable "certificado_arn" {
  description = "ARN do certificado ACM em us-east-2 para dominio_api."
  type        = string
  default     = null

  validation {
    condition     = var.certificado_arn == null || can(regex("^arn:aws:acm:us-east-2:[0-9]{12}:certificate/", var.certificado_arn))
    error_message = "O certificado do API Gateway deve estar em us-east-2 (PRD RNF-011)."
  }
}

variable "limite_taxa" {
  description = "Limite de requisições por segundo no stage $default."
  type        = number
  default     = 100
}

variable "limite_rajada" {
  description = "Limite de rajada (burst) no stage $default."
  type        = number
  default     = 200
}

variable "retencao_logs_dias" {
  description = "Dias de retenção dos logs de acesso do API Gateway no CloudWatch."
  type        = number
  default     = 30
}
