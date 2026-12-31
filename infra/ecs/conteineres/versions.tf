terraform {
  required_version = ">= 1.11"

  required_providers {
    aws = {
      source  = "hashicorp/aws"
      version = "~> 6.0"
    }
  }
}

variable "plataforma_arquivo" {
  description = "Saída \"dados\" de infra/ecs/terraform."
  type        = string
  default     = "plataforma.json"
}

provider "aws" {
  region = local.plataforma.regiao

  default_tags {
    tags = {
      Projeto       = local.plataforma.prefixo
      GerenciadoPor = "terraform"
    }
  }
}
