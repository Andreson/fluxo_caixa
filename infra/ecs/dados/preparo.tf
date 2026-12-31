# Tarefa avulsa que cria usuários, permissões e filas de dentro da VPC: ecs.py preparar-dados.
locals {
  rabbitmq_url  = aws_mq_broker.rabbitmq.instances[0].console_url
  rabbitmq_host = regex("^https://([^:/]+)", local.rabbitmq_url)[0]
  ca_aws        = file("${path.module}/../ca/rds-${local.plataforma.regiao}.pem")
  segredos      = local.plataforma.segredos
  admin_pg      = aws_db_instance.postgres.master_user_secret[0].secret_arn
  admin_docdb   = aws_docdb_cluster.leitura.master_user_secret[0].secret_arn
  admin_mq      = aws_secretsmanager_secret.rabbitmq.arn

  # Um depois do outro; só o último é "essential", porque o fim dele encerra a tarefa.
  preparo = [
    {
      name       = "postgres"
      image      = "public.ecr.aws/docker/library/postgres:17"
      entryPoint = ["bash", "-c"]
      command    = [file("${path.module}/preparar/postgres.sh")]
      ambiente   = { PGHOST = aws_db_instance.postgres.address, PGSSLMODE = "verify-full", CA_AWS = local.ca_aws }
      segredos = merge({
        PGUSER                   = "${local.admin_pg}:username::"
        PGPASSWORD               = "${local.admin_pg}:password::"
        CORE_MIGRACAO_PASSWORD   = "${local.segredos["core-api"]}:CORE_MIGRACAO_PASSWORD::"
        CORE_API_DB_PASSWORD     = "${local.segredos["core-api"]}:CORE_API_DB_PASSWORD::"
        OUTBOX_RELAY_DB_PASSWORD = "${local.segredos["producer-outbox-relay"]}:OUTBOX_RELAY_DB_PASSWORD::"
        }, var.cdc ? {
        OUTBOX_CDC_DB_PASSWORD = "${local.segredos["producer-outbox-relay"]}:OUTBOX_CDC_DB_PASSWORD::"
      } : {})
    },
    {
      name       = "documentdb"
      image      = "public.ecr.aws/docker/library/mongo:8.0"
      entryPoint = ["bash", "-c"]
      command = [join(" ", [
        "printf '%s\\n' \"$CA_AWS\" > /tmp/ca.pem &&",
        "exec mongosh --quiet \"mongodb://$MONGO_HOST:27017/admin?tls=true&replicaSet=rs0&retryWrites=false\"",
        "--tlsCAFile /tmp/ca.pem -u \"$ADMIN_USUARIO\" -p \"$ADMIN_SENHA\" --eval \"$ROTEIRO\"",
      ])]
      ambiente = {
        MONGO_HOST = aws_docdb_cluster.leitura.endpoint, CA_AWS = local.ca_aws
        ROTEIRO    = file("${path.module}/preparar/mongo.js")
      }
      segredos = {
        ADMIN_USUARIO           = "${local.admin_docdb}:username::"
        ADMIN_SENHA             = "${local.admin_docdb}:password::"
        CONSOLIDATION_MONGO_URI = "${local.segredos["consumer-consolidation-data"]}:CONSOLIDATION_MONGO_URI::"
        REPORTS_MONGO_URI       = "${local.segredos["reports-api"]}:REPORTS_MONGO_URI::"
      }
    },
    {
      name       = "rabbitmq"
      image      = "public.ecr.aws/docker/library/python:3.14-slim"
      entryPoint = ["python3", "-c"]
      command    = [file("${path.module}/preparar/rabbitmq.py")]
      ambiente = {
        RABBITMQ_URL = local.rabbitmq_url
        DEFINICOES   = file("${path.module}/../../rabbitmq/definitions.json")
      }
      segredos = {
        ADMIN_INICIAL                   = "${local.admin_mq}:inicial::"
        ADMIN_DEFINITIVA                = "${local.admin_mq}:definitiva::"
        OUTBOX_RELAY_RABBITMQ_PASSWORD  = "${local.segredos["producer-outbox-relay"]}:OUTBOX_RELAY_RABBITMQ_PASSWORD::"
        CONSOLIDATION_RABBITMQ_PASSWORD = "${local.segredos["consumer-consolidation-data"]}:CONSOLIDATION_RABBITMQ_PASSWORD::"
      }
    },
  ]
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

resource "aws_ecs_task_definition" "preparo" {
  family                   = "${local.nome}-preparar-dados"
  requires_compatibilities = ["FARGATE"]
  network_mode             = "awsvpc"
  cpu                      = 512
  memory                   = 1024
  execution_role_arn       = aws_iam_role.preparo.arn

  runtime_platform {
    cpu_architecture        = "ARM64"
    operating_system_family = "LINUX"
  }

  container_definitions = jsonencode([
    for i, c in local.preparo : {
      name        = c.name
      image       = c.image
      entryPoint  = c.entryPoint
      command     = c.command
      essential   = i == length(local.preparo) - 1
      dependsOn   = i == 0 ? [] : [{ containerName = local.preparo[i - 1].name, condition = "SUCCESS" }]
      environment = [for n, v in c.ambiente : { name = n, value = v }]
      secrets     = [for n, v in c.segredos : { name = n, valueFrom = v }]
      logConfiguration = {
        logDriver = "awslogs"
        options = {
          awslogs-group         = aws_cloudwatch_log_group.preparo.name
          awslogs-region        = local.plataforma.regiao
          awslogs-stream-prefix = "preparar"
        }
      }
    }
  ])
}
