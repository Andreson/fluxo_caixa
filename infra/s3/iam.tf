locals {
  confianca_ecs = jsonencode({
    Version = "2012-10-17"
    Statement = [{
      Effect    = "Allow"
      Action    = "sts:AssumeRole"
      Principal = { Service = "ecs-tasks.amazonaws.com" }
      Condition = { StringEquals = { "aws:SourceAccount" = local.conta } }
    }]
  })

  kms_statement = var.kms_key_arn == null ? [] : [{
    Effect   = "Allow"
    Action   = ["kms:Decrypt", "kms:GenerateDataKey"]
    Resource = [var.kms_key_arn]
  }]

  no_cluster   = var.cluster_eks != null
  emissor_oidc = try(trimprefix(data.aws_eks_cluster.este[0].identity[0].oidc[0].issuer, "https://"), "")
}

# --- ECS Fargate: Task Role da core-api para o bucket image_profile ---

resource "aws_iam_role" "core_api_s3" {
  name               = "${var.prefixo}-core-api-s3"
  assume_role_policy = local.confianca_ecs
}

resource "aws_iam_role_policy" "core_api_s3" {
  name = "image-profile-s3"
  role = aws_iam_role.core_api_s3.id
  policy = jsonencode({
    Version = "2012-10-17"
    Statement = concat([
      {
        Effect   = "Allow"
        Action   = ["s3:PutObject", "s3:GetObject", "s3:DeleteObject"]
        Resource = "${aws_s3_bucket.image_profile.arn}/*"
      },
    ], local.kms_statement)
  })
}

# --- GitHub Actions deploy: permite passar a nova Task Role da core-api ao ECS ---
# Obrigatória: sem ela, o deploy da core-api falharia só na hora de registrar a tarefa.

resource "aws_iam_role_policy" "github_passrole_core_api_s3" {
  name = "passrole-core-api-s3"
  role = var.papel_github_deploy
  policy = jsonencode({
    Version = "2012-10-17"
    Statement = [{
      Effect    = "Allow"
      Action    = "iam:PassRole"
      Resource  = aws_iam_role.core_api_s3.arn
      Condition = { StringEquals = { "iam:PassedToService" = "ecs-tasks.amazonaws.com" } }
    }]
  })
}

# --- EKS (opcional): role IRSA da core-api ---

data "aws_eks_cluster" "este" {
  count = local.no_cluster ? 1 : 0
  name  = var.cluster_eks
}

data "aws_iam_openid_connect_provider" "cluster" {
  count = local.no_cluster ? 1 : 0
  url   = data.aws_eks_cluster.este[0].identity[0].oidc[0].issuer
}

resource "aws_iam_role" "eks_core_api_s3" {
  count = local.no_cluster ? 1 : 0
  name  = "${var.prefixo}-eks-core-api-s3"

  assume_role_policy = jsonencode({
    Version = "2012-10-17"
    Statement = [{
      Effect    = "Allow"
      Action    = "sts:AssumeRoleWithWebIdentity"
      Principal = { Federated = data.aws_iam_openid_connect_provider.cluster[0].arn }
      Condition = {
        StringEquals = {
          "${local.emissor_oidc}:aud" = "sts.amazonaws.com"
          "${local.emissor_oidc}:sub" = "system:serviceaccount:${var.namespace}:core-api"
        }
      }
    }]
  })
}

resource "aws_iam_role_policy" "eks_core_api_s3" {
  count = local.no_cluster ? 1 : 0
  name  = "image-profile-s3"
  role  = aws_iam_role.eks_core_api_s3[0].id
  policy = jsonencode({
    Version = "2012-10-17"
    Statement = concat([
      {
        Effect   = "Allow"
        Action   = ["s3:PutObject", "s3:GetObject", "s3:DeleteObject"]
        Resource = "${aws_s3_bucket.image_profile.arn}/*"
      },
    ], local.kms_statement)
  })
}
