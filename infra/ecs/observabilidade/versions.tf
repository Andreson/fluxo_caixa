terraform {
  required_version = ">= 1.11"

  required_providers {
    aws = {
      source  = "hashicorp/aws"
      version = "~> 6.0"
    }
  }

  # Em produção, guarde o state em um bucket S3 criptografado e versionado:
  # backend "s3" {
  #   bucket       = "<bucket-do-state>"
  #   key          = "fluxo-caixa/observabilidade.tfstate"
  #   region       = "us-east-2"
  #   encrypt      = true
  #   use_lockfile = true
  # }
}

variable "plataforma_arquivo" {
  description = "Saída \"dados\" de infra/ecs/terraform."
  type        = string
  default     = "plataforma.json"
}

locals {
  plataforma = jsondecode(file("${path.module}/${var.plataforma_arquivo}"))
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
