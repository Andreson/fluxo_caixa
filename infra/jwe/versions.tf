terraform {
  # 1.11 é a primeira versão com argumentos write-only, que mantêm a chave privada fora do state.
  required_version = ">= 1.11"

  required_providers {
    aws = {
      source  = "hashicorp/aws"
      version = "~> 6.0"
    }
    helm = {
      source  = "hashicorp/helm"
      version = "~> 3.0"
    }
    tls = {
      source  = "hashicorp/tls"
      version = "~> 4.1"
    }
  }

  # Em produção, guarde o state em um bucket S3 criptografado e versionado:
  # backend "s3" {
  #   bucket       = "<bucket-do-state>"
  #   key          = "fluxo-caixa/jwe.tfstate"
  #   region       = "sa-east-1"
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

provider "helm" {
  kubernetes = {
    host                   = try(data.aws_eks_cluster.este[0].endpoint, null)
    cluster_ca_certificate = try(base64decode(data.aws_eks_cluster.este[0].certificate_authority[0].data), null)
    exec = {
      api_version = "client.authentication.k8s.io/v1beta1"
      command     = "aws"
      args        = ["eks", "get-token", "--cluster-name", coalesce(var.cluster_eks, "nenhum"), "--region", var.regiao]
    }
  }
}
