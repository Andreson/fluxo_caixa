variable "regiao" {
  description = "Região da AWS onde o User Pool do Cognito será criado."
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
    error_message = "Use de 3 a 20 letras minúsculas, números ou hífens."
  }
}

variable "origens_frontend" {
  description = "Origens HTTPS autorizadas para callback e logout do frontend (ex.: [\"https://app.suaempresa.com.br\"])."
  type        = list(string)

  validation {
    condition     = length(var.origens_frontend) > 0 && alltrue([for u in var.origens_frontend : startswith(u, "https://")])
    error_message = "Informe ao menos uma origem começando com https://."
  }
}

variable "dominio_prefixo" {
  description = "Prefixo único na região para o domínio gerenciado do Cognito. Se nulo, usa <prefixo>-<account_id>."
  type        = string
  default     = null

  validation {
    condition     = var.dominio_prefixo == null || can(regex("^[a-z0-9]([a-z0-9-]{0,61}[a-z0-9])?$", var.dominio_prefixo))
    error_message = "Use apenas letras minúsculas, números e hífens (máximo de 63 caracteres)."
  }
}

variable "habilitar_cliente_postman" {
  description = "Cria o cliente público 'postman' (USER_PASSWORD_AUTH), equivalente ao do Keycloak local. Não use em produção."
  type        = bool
  default     = false
}

variable "importar_usuarios_iniciais" {
  description = "Importa os usuários definidos em arquivo_usuarios (padrão: os 4 usuários de referência do Keycloak)."
  type        = bool
  default     = false
}

variable "arquivo_usuarios" {
  description = "Caminho para o JSON de usuários iniciais. Se nulo, usa usuarios-iniciais.json desta pasta."
  type        = string
  default     = null
}

variable "senha_temporaria_inicial" {
  description = "Senha aplicada na criação dos usuários iniciais (passe via TF_VAR_senha_temporaria_inicial, fora do Git)."
  type        = string
  sensitive   = true
  default     = null

  validation {
    condition = var.senha_temporaria_inicial == null || (
      length(var.senha_temporaria_inicial) >= 12 &&
      can(regex("[a-z]", var.senha_temporaria_inicial)) &&
      can(regex("[A-Z]", var.senha_temporaria_inicial)) &&
      can(regex("[0-9]", var.senha_temporaria_inicial)) &&
      can(regex("[^a-zA-Z0-9]", var.senha_temporaria_inicial))
    )
    error_message = "A senha inicial precisa ter ao menos 12 caracteres, com letra minúscula, maiúscula, número e símbolo."
  }
}

variable "definir_senha_permanente" {
  description = "Se false (padrão), define senha temporária exigindo troca no primeiro login. Use true apenas em homologação/dev."
  type        = bool
  default     = false
}

variable "retencao_logs_dias" {
  description = "Dias de retenção dos logs da Lambda de claims no CloudWatch."
  type        = number
  default     = 30
}

variable "protecao_exclusao" {
  description = "Impede apagar o User Pool. Mude para false e aplique antes de um terraform destroy."
  type        = bool
  default     = true
}
