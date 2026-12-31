# Bucket do state e role usados pelos workflows terraform-*.yml. Aplique uma vez, na sua máquina, com um
# usuário administrador: os workflows dependem destes recursos e não podem criá-los (docs/terraform-actions.md).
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
  region = var.regiao

  default_tags {
    tags = {
      Projeto       = var.prefixo
      GerenciadoPor = "terraform"
    }
  }
}

variable "regiao" {
  description = "Região da AWS."
  type        = string
  default     = "us-east-2"

  validation {
    condition     = var.regiao == "us-east-2"
    error_message = "Toda a infraestrutura fica em us-east-2 (PRD RNF-011)."
  }
}

variable "prefixo" {
  description = "Prefixo dos recursos que a role pode administrar. Precisa ser o mesmo dos demais módulos."
  type        = string
  default     = "fluxo-caixa"
}

variable "github_sujeito" {
  description = "Repositório autorizado, no formato imutável do GitHub (gh api repos/DONO/REPO/actions/oidc/customization/sub)."
  type        = string
  default     = "repo:Andreson@3244260/fluxo_caixa@1519155093"

  validation {
    condition     = can(regex("^repo:[^*?:]+$", var.github_sujeito))
    error_message = "Informe um único repositório, sem curingas."
  }
}

data "aws_caller_identity" "atual" {}

locals {
  conta       = data.aws_caller_identity.atual.account_id
  github_oidc = "token.actions.githubusercontent.com"
  provedor    = "arn:aws:iam::${local.conta}:oidc-provider/${local.github_oidc}"
  role        = "${var.prefixo}-terraform"
  role_arn    = "arn:aws:iam::${local.conta}:role/${local.role}"
  bucket      = "${var.prefixo}-tfstate-${local.conta}"
  bucket_arn  = "arn:aws:s3:::${local.bucket}"
}

resource "aws_s3_bucket" "state" {
  bucket = local.bucket

  lifecycle {
    prevent_destroy = true
  }
}

resource "aws_s3_bucket_versioning" "state" {
  bucket = aws_s3_bucket.state.id

  versioning_configuration {
    status = "Enabled"
  }
}

resource "aws_s3_bucket_server_side_encryption_configuration" "state" {
  bucket = aws_s3_bucket.state.id

  rule {
    apply_server_side_encryption_by_default {
      sse_algorithm = "AES256"
    }
  }
}

resource "aws_s3_bucket_public_access_block" "state" {
  bucket                  = aws_s3_bucket.state.id
  block_public_acls       = true
  block_public_policy     = true
  ignore_public_acls      = true
  restrict_public_buckets = true
}

resource "aws_s3_bucket_policy" "state" {
  bucket     = aws_s3_bucket.state.id
  depends_on = [aws_s3_bucket_public_access_block.state]

  policy = jsonencode({
    Version = "2012-10-17"
    Statement = [{
      Sid       = "SomenteTls"
      Effect    = "Deny"
      Principal = "*"
      Action    = "s3:*"
      Resource  = [local.bucket_arn, "${local.bucket_arn}/*"]
      Condition = { Bool = { "aws:SecureTransport" = "false" } }
    }]
  })
}

output "bucket_state" {
  description = "Segredo TF_STATE_BUCKET do ambiente aws-infra no GitHub."
  value       = aws_s3_bucket.state.id
}

output "role_arn" {
  description = "Segredo TF_AWS_ROLE_ARN do ambiente aws-infra no GitHub."
  value       = aws_iam_role.terraform.arn
}
