variable "regiao" {
  description = "Região da AWS onde o bucket S3 será criado."
  type        = string
  default     = "us-east-2"

  validation {
    condition     = var.regiao == "us-east-2"
    error_message = "Toda a infraestrutura fica em us-east-2 (PRD RNF-011)."
  }
}

variable "prefixo" {
  description = "Prefixo dos nomes dos recursos (compatível com a policy da role do GitHub Terraform)."
  type        = string
  default     = "fluxo-caixa"

  validation {
    condition     = can(regex("^[a-z][a-z0-9-]{1,18}[a-z0-9]$", var.prefixo))
    error_message = "Use de 3 a 20 letras minúsculas, números ou hífens."
  }
}

variable "sufixo_bucket_image_profile" {
  description = "Sufixo do bucket de fotos de perfil. O S3 proíbe underscore (_), portanto image_profile usa hífen (image-profile)."
  type        = string
  default     = "image-profile"

  validation {
    condition     = can(regex("^[a-z0-9]([a-z0-9-]{0,28}[a-z0-9])?$", var.sufixo_bucket_image_profile))
    error_message = "Use apenas letras minúsculas, números e hífens (o AWS S3 não aceita '_'), de 1 a 30 caracteres."
  }
}

variable "origens_cors" {
  description = "Origens HTTPS autorizadas no CORS do bucket image_profile para upload direto via URL pré-assinada."
  type        = list(string)

  validation {
    condition     = length(var.origens_cors) > 0 && alltrue([for u in var.origens_cors : startswith(u, "https://")])
    error_message = "Informe ao menos uma origem começando com https://."
  }
}

variable "retencao_pendentes_image_profile_dias" {
  description = "Dias para expirar uploads não confirmados no prefixo pendentes/ do bucket image_profile (spec 004 FR-018)."
  type        = number
  default     = 1

  validation {
    condition     = var.retencao_pendentes_image_profile_dias >= 1 && var.retencao_pendentes_image_profile_dias <= 7
    error_message = "A retenção de uploads pendentes deve estar entre 1 e 7 dias."
  }
}

variable "validade_upload_image_profile_segundos" {
  description = "Validade máxima aceita pela policy do bucket image_profile para URLs pré-assinadas de upload (spec 004 FR-015: 5 min)."
  type        = number
  default     = 300

  validation {
    condition     = var.validade_upload_image_profile_segundos >= 60 && var.validade_upload_image_profile_segundos <= 300
    error_message = "A validade máxima de upload deve estar entre 60 e 300 segundos."
  }
}

variable "validade_leitura_image_profile_segundos" {
  description = "Validade máxima aceita pela policy do bucket image_profile para URLs pré-assinadas de leitura (spec 004 FR-021)."
  type        = number
  default     = 900

  validation {
    condition     = var.validade_leitura_image_profile_segundos >= 60 && var.validade_leitura_image_profile_segundos <= 3600
    error_message = "A validade máxima de leitura deve estar entre 60 e 3600 segundos."
  }
}

variable "versionamento_image_profile" {
  description = "Habilita versionamento no bucket image_profile. Desligado por padrão para garantir purga real em até 24h (spec 004 FR-018)."
  type        = bool
  default     = false
}

variable "kms_key_arn" {
  description = "ARN opcional de chave KMS em us-east-2 para criptografia SSE-KMS do bucket. Se nulo, usa SSE-S3 (AES256)."
  type        = string
  default     = null

  validation {
    condition     = var.kms_key_arn == null || can(regex("^arn:aws:kms:us-east-2:[0-9]{12}:key/", var.kms_key_arn))
    error_message = "A chave KMS deve pertencer à região us-east-2."
  }
}

variable "protecao_exclusao" {
  description = "Impede o destroy de apagar um bucket com fotos. Mude para false em homologação ou antes de destroy."
  type        = bool
  default     = true
}

variable "papel_github_deploy" {
  description = "Nome da role de deploy do GitHub Actions (ex.: fluxo-caixa-github-deploy), que recebe iam:PassRole na task role da core-api."
  type        = string

  validation {
    condition     = can(regex("^[A-Za-z0-9+=,.@_-]{1,64}$", var.papel_github_deploy))
    error_message = "Informe o nome da role de deploy, não o ARN."
  }
}

variable "cluster_eks" {
  description = "Nome opcional de um cluster EKS existente para criar a role IRSA da core-api."
  type        = string
  default     = null
}

variable "namespace" {
  description = "Namespace dos serviços no cluster EKS (usado quando cluster_eks é informado)."
  type        = string
  default     = "fluxo-caixa"
}
