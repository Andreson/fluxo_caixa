# Leitura das chaves pelo External Secrets, restrita a uma service account do namespace (IRSA).

locals {
  no_cluster      = var.cluster_eks != null
  service_account = "leitor-jwe"
  emissor_oidc    = try(trimprefix(data.aws_eks_cluster.este[0].identity[0].oidc[0].issuer, "https://"), "")
}

data "aws_eks_cluster" "este" {
  count = local.no_cluster ? 1 : 0
  name  = var.cluster_eks
}

data "aws_iam_openid_connect_provider" "cluster" {
  count = local.no_cluster ? 1 : 0
  url   = data.aws_eks_cluster.este[0].identity[0].oidc[0].issuer
}

resource "aws_iam_role" "leitor_jwe" {
  count = local.no_cluster ? 1 : 0
  name  = "${var.prefixo}-leitor-jwe"

  assume_role_policy = jsonencode({
    Version = "2012-10-17"
    Statement = [{
      Effect    = "Allow"
      Action    = "sts:AssumeRoleWithWebIdentity"
      Principal = { Federated = data.aws_iam_openid_connect_provider.cluster[0].arn }
      Condition = {
        StringEquals = {
          "${local.emissor_oidc}:aud" = "sts.amazonaws.com"
          "${local.emissor_oidc}:sub" = "system:serviceaccount:${var.namespace}:${local.service_account}"
        }
      }
    }]
  })
}

resource "aws_iam_role_policy" "leitor_jwe" {
  count = local.no_cluster ? 1 : 0
  name  = "ler-chaves-jwe"
  role  = aws_iam_role.leitor_jwe[0].id

  policy = jsonencode({
    Version = "2012-10-17"
    Statement = [{
      Effect   = "Allow"
      Action   = ["secretsmanager:GetSecretValue", "secretsmanager:DescribeSecret"]
      Resource = [for s in aws_secretsmanager_secret.jwe : s.arn]
    }]
  })
}
