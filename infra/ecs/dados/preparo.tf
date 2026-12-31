# Permissões e log da tarefa que cria usuários, permissões e filas. A tarefa em si fica em
# infra/ecs/manifestos/preparar-dados e é executada pelo GitHub Actions.
locals {
  rabbitmq_url  = aws_mq_broker.rabbitmq.instances[0].console_url
  rabbitmq_host = regex("^https://([^:/]+)", local.rabbitmq_url)[0]
  segredos      = local.plataforma.segredos
  admin_pg      = aws_db_instance.postgres.master_user_secret[0].secret_arn
  admin_docdb   = aws_docdb_cluster.leitura.master_user_secret[0].secret_arn
  admin_mq      = aws_secretsmanager_secret.rabbitmq.arn
}

resource "aws_cloudwatch_log_group" "preparo" {
  name              = "/ecs/${local.nome}/preparar-dados"
  retention_in_days = 30
}

data "aws_caller_identity" "atual" {}

# Lê as senhas de administrador: só esta tarefa usa esta role.
resource "aws_iam_role" "preparo" {
  name = "${local.nome}-preparar-dados"
  assume_role_policy = jsonencode({
    Version = "2012-10-17"
    Statement = [{
      Effect    = "Allow"
      Action    = "sts:AssumeRole"
      Principal = { Service = "ecs-tasks.amazonaws.com" }
      Condition = { StringEquals = { "aws:SourceAccount" = data.aws_caller_identity.atual.account_id } }
    }]
  })
}

resource "aws_iam_role_policy" "preparo" {
  name = "iniciar-tarefa"
  role = aws_iam_role.preparo.id
  policy = jsonencode({
    Version = "2012-10-17"
    Statement = [
      {
        Effect   = "Allow"
        Action   = ["logs:CreateLogStream", "logs:PutLogEvents"]
        Resource = "${aws_cloudwatch_log_group.preparo.arn}:*"
      },
      {
        Effect = "Allow"
        Action = "secretsmanager:GetSecretValue"
        Resource = concat(
          [local.admin_pg, local.admin_docdb, local.admin_mq],
          [for app in ["core-api", "producer-outbox-relay", "consumer-consolidation-data", "reports-api"] : local.segredos[app]]
        )
      },
    ]
  })
}

# O GitHub Actions registra e executa a tarefa com a role criada em infra/ecs/terraform/github.tf.
resource "aws_iam_role_policy" "github" {
  count = local.plataforma.github_role == null ? 0 : 1

  name = "preparar-dados"
  role = local.plataforma.github_role
  policy = jsonencode({
    Version = "2012-10-17"
    Statement = [
      {
        Effect    = "Allow"
        Action    = ["ecs:RunTask"]
        Resource  = ["arn:aws:ecs:${local.plataforma.regiao}:${data.aws_caller_identity.atual.account_id}:task-definition/${local.nome}-preparar-dados:*"]
        Condition = { ArnEquals = { "ecs:cluster" = local.plataforma.cluster_arn } }
      },
      {
        Effect   = "Allow"
        Action   = ["ecs:DescribeTasks"]
        Resource = ["${replace(local.plataforma.cluster_arn, ":cluster/", ":task/")}/*"]
      },
      {
        Effect    = "Allow"
        Action    = ["iam:PassRole"]
        Resource  = [aws_iam_role.preparo.arn]
        Condition = { StringEquals = { "iam:PassedToService" = "ecs-tasks.amazonaws.com" } }
      },
    ]
  })
}
