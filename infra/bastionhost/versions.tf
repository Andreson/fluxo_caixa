terraform {
  required_version = ">= 1.11"

  required_providers {
    aws = {
      source  = "hashicorp/aws"
      version = "~> 6.0"
    }
  }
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
