variable "regiao" {
  description = "Região da AWS. Precisa ser a mesma do ALB, por causa do certificado do ACM."
  type        = string
  default     = "sa-east-1"
}

variable "prefixo" {
  description = "Prefixo dos nomes dos recursos."
  type        = string
  default     = "fluxo-caixa"
}

variable "zona_route53" {
  description = "Zona pública já existente no Route 53, por exemplo suaempresa.com.br."
  type        = string
}

variable "dominio" {
  description = "Domínio público do sistema, dentro da zona. Frontend e APIs usam o mesmo."
  type        = string
}

variable "jwe_kids" {
  description = "Identificadores (kid) das chaves JWE existentes. Retirar um kid agenda a exclusão da chave."
  type        = set(string)

  validation {
    condition     = length(var.jwe_kids) > 0 && alltrue([for k in var.jwe_kids : can(regex("^[a-z0-9]+(-[a-z0-9]+)*$", k))])
    error_message = "Informe ao menos um kid, só com letras minúsculas, números e hífens, como 2027-01."
  }
}

variable "jwe_kid_ativo" {
  description = "Chave publicada para cifrar. As demais só decifram."
  type        = string

  validation {
    condition     = contains(var.jwe_kids, var.jwe_kid_ativo)
    error_message = "jwe_kid_ativo precisa estar em jwe_kids."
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
}

variable "cluster_eks" {
  description = "Nome do cluster EKS já existente. Sem ele, só os recursos da AWS são criados."
  type        = string
  default     = null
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
