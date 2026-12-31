variable "regiao" {
  description = "Região da AWS. Precisa ser a mesma do ALB, por causa do certificado do ACM."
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
}

variable "dominio" {
  description = "Domínio público do sistema. Frontend e APIs usam o mesmo."
  type        = string
}

variable "jwe_kids" {
  description = "Identificadores (kid) das chaves JWE existentes. Retirar um kid agenda a exclusão da chave. Vazio cria só o certificado."
  type        = set(string)
  default     = []

  validation {
    condition     = alltrue([for k in var.jwe_kids : can(regex("^[a-z0-9]+(-[a-z0-9]+)*$", k))])
    error_message = "Use só letras minúsculas, números e hífens no kid, como 2027-01."
  }
}

variable "jwe_kid_ativo" {
  description = "Chave publicada para cifrar. As demais só decifram."
  type        = string
  default     = null

  validation {
    condition     = var.jwe_kid_ativo == null ? length(var.jwe_kids) == 0 : contains(var.jwe_kids, var.jwe_kid_ativo)
    error_message = "jwe_kid_ativo precisa estar em jwe_kids; sem chaves, deixe os dois vazios."
  }
}

variable "jwe_modo" {
  description = "Modo do JWE na core-api: disabled, optional ou required (research D14)."
  type        = string
  default     = "disabled"

  validation {
    condition     = contains(["disabled", "optional", "required"], var.jwe_modo)
    error_message = "Use disabled, optional ou required."
  }
  validation {
    condition     = var.jwe_modo == "disabled" || length(var.jwe_kids) > 0
    error_message = "Os modos optional e required exigem ao menos uma chave em jwe_kids."
  }
}

variable "cluster_eks" {
  description = "Nome do cluster EKS já existente. Sem ele, só os recursos da AWS são criados."
  type        = string
  default     = null

  validation {
    condition     = var.cluster_eks == null || length(var.jwe_kids) > 0
    error_message = "O cluster recebe as chaves JWE: informe jwe_kids."
  }
}

variable "namespace" {
  description = "Namespace dos serviços no cluster."
  type        = string
  default     = "fluxo-caixa"
}

variable "servicos_tls" {
  description = "Services do Kubernetes que recebem certificado interno."
  type        = set(string)
  default     = ["core-api", "reports-api", "frontend"]
}

variable "instalar_cert_manager" {
  description = "Instala o cert-manager. Use false se o cluster já o tiver."
  type        = bool
  default     = true
}

variable "instalar_external_secrets" {
  description = "Instala o External Secrets Operator. Use false se o cluster já o tiver."
  type        = bool
  default     = true
}
