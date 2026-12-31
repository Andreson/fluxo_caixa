# Os cinco serviços. "uid" e "gid" são os donos dos dados no EFS; sem eles, o serviço não guarda nada.
locals {
  plataforma = jsondecode(file("${path.module}/${var.plataforma_arquivo}"))
  nome       = local.plataforma.prefixo
  dominio    = "${local.nome}.interno"
  conta      = data.aws_caller_identity.atual.account_id

  servicos = {
    postgres = { porta = 5432, apps = ["core-api", "producer-outbox-relay"], uid = 999, gid = 999 }
    mongo    = { porta = 27017, apps = ["consumer-consolidation-data", "reports-api"], uid = 999, gid = 999 }
    rabbitmq = { porta = 5671, apps = ["producer-outbox-relay", "consumer-consolidation-data"], uid = 100, gid = 101 }
    redis    = { porta = 6379, apps = ["reports-api"], uid = null, gid = null }
    keycloak = { porta = 8443, apps = ["core-api"], uid = null, gid = null }
  }

  com_dados   = { for n, s in local.servicos : n => s if s.uid != null }
  keycloak_sg = aws_security_group.servico["keycloak"].id

  # Segredos das aplicações que cada serviço também lê, para as senhas existirem em um lugar só.
  segredos_das_apps = {
    postgres = ["core-api", "producer-outbox-relay"]
    mongo    = ["consumer-consolidation-data", "reports-api"]
    rabbitmq = ["producer-outbox-relay", "consumer-consolidation-data"]
    redis    = ["reports-api"]
    keycloak = ["core-api"] # o segredo do cliente de gestão de usuários
  }
}

data "aws_caller_identity" "atual" {}

resource "aws_cloudwatch_log_group" "servico" {
  for_each = local.servicos

  name              = "/ecs/${local.nome}/${each.key}"
  retention_in_days = 30
}

# Só o lugar dos segredos: os valores são gravados por infra/scripts/ecs_conteineres.py.
resource "aws_secretsmanager_secret" "servico" {
  for_each = local.servicos

  name        = "${local.nome}/conteineres/${each.key}"
  description = "Senhas e certificado interno de ${each.key}"
}

resource "aws_ecr_repository" "keycloak" {
  name                 = "${local.nome}/keycloak"
  image_tag_mutability = "IMMUTABLE"

  image_scanning_configuration {
    scan_on_push = true
  }
}

# --- Nomes internos: postgres.<prefixo>.interno ---

resource "aws_service_discovery_private_dns_namespace" "interno" {
  name = local.dominio
  vpc  = local.plataforma.vpc_id
}

resource "aws_service_discovery_service" "servico" {
  for_each = local.servicos

  name = each.key

  dns_config {
    namespace_id   = aws_service_discovery_private_dns_namespace.interno.id
    routing_policy = "MULTIVALUE"

    dns_records {
      type = "A"
      ttl  = 10
    }
  }

  # O valor é sempre 1, mas precisa ser dito: o provider não envia o bloco vazio à AWS.
  health_check_custom_config {
    failure_threshold = 1
  }
}

# --- Permissões: cada serviço só lê o próprio segredo e os das aplicações que o usam ---

resource "aws_iam_role" "execucao" {
  for_each = local.servicos

  name = "${local.nome}-${each.key}-execucao"
  assume_role_policy = jsonencode({
    Version = "2012-10-17"
    Statement = [{
      Effect    = "Allow"
      Action    = "sts:AssumeRole"
      Principal = { Service = "ecs-tasks.amazonaws.com" }
      Condition = { StringEquals = { "aws:SourceAccount" = local.conta } }
    }]
  })
}

resource "aws_iam_role_policy" "execucao" {
  for_each = local.servicos

  name = "iniciar-tarefa"
  role = aws_iam_role.execucao[each.key].id
  policy = jsonencode({
    Version = "2012-10-17"
    Statement = concat([
      {
        Effect   = "Allow"
        Action   = ["logs:CreateLogStream", "logs:PutLogEvents"]
        Resource = ["${aws_cloudwatch_log_group.servico[each.key].arn}:*"]
      },
      {
        Effect = "Allow"
        Action = ["secretsmanager:GetSecretValue"]
        Resource = concat(
          [aws_secretsmanager_secret.servico[each.key].arn],
          [for app in local.segredos_das_apps[each.key] : local.plataforma.segredos[app]],
          each.key == "postgres" ? [aws_secretsmanager_secret.servico["keycloak"].arn] : [],
        )
      },
      ], each.key != "keycloak" ? [] : [
      { Effect = "Allow", Action = ["ecr:GetAuthorizationToken"], Resource = ["*"] },
      {
        Effect   = "Allow"
        Action   = ["ecr:BatchCheckLayerAvailability", "ecr:BatchGetImage", "ecr:GetDownloadUrlForLayer"]
        Resource = [aws_ecr_repository.keycloak.arn]
      },
    ])
  })
}

# O deploy pelo GitHub Actions usa a role criada em infra/ecs/terraform/github.tf.
resource "aws_iam_role_policy" "github" {
  count = local.plataforma.github_role == null ? 0 : 1

  name = "deploy-conteineres"
  role = local.plataforma.github_role
  policy = jsonencode({
    Version = "2012-10-17"
    Statement = [
      {
        Effect    = "Allow"
        Action    = ["iam:PassRole"]
        Resource  = [for r in aws_iam_role.execucao : r.arn]
        Condition = { StringEquals = { "iam:PassedToService" = "ecs-tasks.amazonaws.com" } }
      },
      {
        Effect = "Allow"
        Action = [
          "ecr:BatchCheckLayerAvailability", "ecr:BatchGetImage", "ecr:DescribeImages", "ecr:GetDownloadUrlForLayer",
          "ecr:InitiateLayerUpload", "ecr:UploadLayerPart", "ecr:CompleteLayerUpload", "ecr:PutImage",
        ]
        Resource = [aws_ecr_repository.keycloak.arn]
      },
      # Para conferir se o contêiner "preparar" terminou bem.
      {
        Effect   = "Allow"
        Action   = ["ecs:DescribeTasks"]
        Resource = ["${replace(local.plataforma.cluster_arn, ":cluster/", ":task/")}/*"]
      },
      {
        Effect    = "Allow"
        Action    = ["ecs:ListTasks"]
        Resource  = ["*"]
        Condition = { ArnEquals = { "ecs:cluster" = local.plataforma.cluster_arn } }
      },
    ]
  })
}

output "conteineres" {
  description = "Valores lidos por infra/scripts/ecs_conteineres.py."
  value = {
    DOMINIO         = local.plataforma.dominio
    DOMINIO_INTERNO = local.dominio
    EFS_ID          = aws_efs_file_system.dados.id
    apps = {
      for n, s in local.servicos : n => {
        REPOSITORIO        = n == "keycloak" ? aws_ecr_repository.keycloak.repository_url : null
        EXECUTION_ROLE_ARN = aws_iam_role.execucao[n].arn
        SEGREDO_ARN        = aws_secretsmanager_secret.servico[n].arn
        LOG_GROUP          = aws_cloudwatch_log_group.servico[n].name
        SECURITY_GROUP     = aws_security_group.servico[n].id
        ACCESS_POINT_ID    = try(aws_efs_access_point.dados[n].id, null)
        REGISTRO_ARN       = try(aws_service_discovery_service.servico[n].arn, null)
        TARGET_GROUP_ARN   = n == "keycloak" ? aws_lb_target_group.keycloak.arn : null
      }
    }
  }

  depends_on = [aws_lb_listener_rule.keycloak, aws_efs_mount_target.dados, aws_iam_role_policy.execucao]
}
