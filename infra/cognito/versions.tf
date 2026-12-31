terraform {
  required_version = ">= 1.11"

  required_providers {
    aws = {
      source  = "hashicorp/aws"
      version = "~> 6.0"
    }
    archive = {
      source  = "hashicorp/archive"
      version = "~> 2.0"
    }
  }

  # Em produção, guarde o state em um bucket S3 criptografado e versionado:
  # backend "s3" {
  #   bucket       = "<bucket-do-state>"
  #   key          = "fluxo-caixa/cognito.tfstate"
  #   region       = "us-east-2"
  #   encrypt      = true
  #   use_lockfile = true
  # }
}

provider "aws" {
  region = var.regiao

  default_tags {
    tags = {
      Projeto       = var.prefixo
      GerenciadoPor = "terraform"
    }
  }
}
