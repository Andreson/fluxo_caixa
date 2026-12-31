data "aws_caller_identity" "atual" {}

locals {
  confianca_ecs = jsonencode({
    Version = "2012-10-17"
    Statement = [{
      Effect    = "Allow"
      Action    = "sts:AssumeRole"
      Principal = { Service = "ecs-tasks.amazonaws.com" }
      Condition = { StringEquals = { "aws:SourceAccount" = data.aws_caller_identity.atual.account_id } }
    }]
  })
}

# Role de execução: usada pelo ECS para iniciar a tarefa. Cada aplicação só lê os próprios segredos.
resource "aws_iam_role" "execucao" {
  for_each = local.apps

  name               = "${var.prefixo}-${each.key}-execucao"
  assume_role_policy = local.confianca_ecs
}

resource "aws_iam_role_policy" "execucao" {
  for_each = local.apps

  name = "iniciar-tarefa"
  role = aws_iam_role.execucao[each.key].id
  policy = jsonencode({
    Version = "2012-10-17"
    Statement = [
      { Effect = "Allow", Action = "ecr:GetAuthorizationToken", Resource = "*" },
      {
        Effect   = "Allow"
        Action   = ["ecr:BatchCheckLayerAvailability", "ecr:BatchGetImage", "ecr:GetDownloadUrlForLayer"]
        Resource = aws_ecr_repository.app[each.key].arn
      },
      {
        Effect   = "Allow"
        Action   = ["logs:CreateLogStream", "logs:PutLogEvents"]
        Resource = "${aws_cloudwatch_log_group.app[each.key].arn}:*"
      },
      { Effect = "Allow", Action = "secretsmanager:GetSecretValue", Resource = aws_secretsmanager_secret.app[each.key].arn },
    ]
  })
}

# Role da tarefa: usada pelo código. Só a reports-api acessa a AWS, para as exportações.
resource "aws_iam_role" "reports_api" {
  name               = "${var.prefixo}-reports-api"
  assume_role_policy = local.confianca_ecs
}

resource "aws_iam_role_policy" "reports_api" {
  name = "exportacoes"
  role = aws_iam_role.reports_api.id
  policy = jsonencode({
    Version = "2012-10-17"
    Statement = [{
      Effect   = "Allow"
      Action   = ["s3:PutObject", "s3:GetObject", "s3:DeleteObject"]
      Resource = "${aws_s3_bucket.exportacoes.arn}/*"
    }]
  })
}
