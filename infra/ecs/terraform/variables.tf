variable "regiao" {
  description = "Região da AWS, a mesma do certificado do ACM."
  type        = string
  default     = "us-east-2"

  validation {
    condition     = var.regiao == "us-east-2"
    error_message = "Toda a infraestrutura fica em us-east-2 (PRD RNF-011)."
  }
}

variable "prefixo" {
  description = "Prefixo dos nomes dos recursos."
  type        = string
  default     = "fluxo-caixa"

  validation {
    condition     = can(regex("^[a-z][a-z0-9-]{1,18}[a-z0-9]$", var.prefixo))
    error_message = "Use de 3 a 20 letras minúsculas, números ou hífens; o ALB limita o tamanho dos nomes."
  }
}

variable "dominio" {
  description = "Domínio público do sistema, coberto pelo certificado."
  type        = string
}

variable "certificado_arn" {
  description = "Certificado público do ACM: saída certificado_arn de infra/jwe."
  type        = string

  validation {
    condition     = can(regex("^arn:aws:acm:us-east-2:[0-9]{12}:certificate/", var.certificado_arn))
    error_message = "O ALB só aceita certificado da própria região: emita-o em us-east-2 com infra/jwe."
  }
}

variable "cidr" {
  description = "Faixa de endereços da VPC."
  type        = string
  default     = "10.20.0.0/16"
}

variable "nat_por_zona" {
  description = "Um NAT em cada zona. Com false há um só: custa menos, mas a queda da zona dele isola as tarefas."
  type        = bool
  default     = true
}

variable "limite_requisicoes" {
  description = "Máximo de requisições por endereço de origem a cada 5 minutos."
  type        = number
  default     = 2000
}

variable "retencao_logs_dias" {
  description = "Dias de retenção dos logs no CloudWatch."
  type        = number
  default     = 30
}

variable "protecao_exclusao" {
  description = "Impede apagar o ALB. Mude para false e aplique antes de um terraform destroy."
  type        = bool
  default     = true
}
