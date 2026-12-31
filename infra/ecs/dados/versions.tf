terraform {
  required_version = ">= 1.11"

  required_providers {
    aws = {
      source  = "hashicorp/aws"
      version = "~> 6.0"
    }
    random = {
      source  = "hashicorp/random"
      version = "~> 3.7"
    }
  }

  # Em produção, guarde o state em um bucket S3 criptografado e versionado:
  # backend "s3" {
  #   bucket       = "<bucket-do-state>"
  #   key          = "fluxo-caixa/dados.tfstate"
  #   region       = "sa-east-1"
  #   encrypt      = true
  #   use_lockfile = true
  # }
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
