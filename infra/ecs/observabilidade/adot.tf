data "aws_caller_identity" "atual" {}

locals {
  nome        = local.plataforma.prefixo
  conta       = data.aws_caller_identity.atual.account_id
  dominio_obs = "observabilidade.${local.plataforma.prefixo}.interno"

  confianca_ecs = jsonencode({
    Version = "2012-10-17"
    Statement = [{
      Effect    = "Allow"
      Action    = "sts:AssumeRole"
      Principal = { Service = "ecs-tasks.amazonaws.com" }
      Condition = { StringEquals = { "aws:SourceAccount" = local.conta } }
    }]
  })
}

resource "aws_cloudwatch_log_group" "adot" {
  name              = "/ecs/${local.nome}/adot-collector"
  retention_in_days = var.retencao_logs_dias
}

resource "aws_cloudwatch_log_group" "emf" {
  name              = "/aws/ecs/containerinsights/${local.nome}/prometheus"
  retention_in_days = var.retencao_logs_dias
}

resource "aws_ssm_parameter" "adot_config" {
  name = "/${local.nome}/observabilidade/adot-config"
  type = "String"
  tier = "Advanced"
  value = templatefile("${path.module}/adot-config.yaml.tpl", {
    cluster            = local.nome
    regiao             = local.plataforma.regiao
    prefixo            = local.nome
    namespace_metricas = var.namespace_metricas
    log_group_emf      = aws_cloudwatch_log_group.emf.name
    intervalo_coleta   = var.intervalo_coleta
  })

  lifecycle {
    precondition {
      condition     = local.plataforma.regiao == "us-east-2"
      error_message = "Toda a infraestrutura fica em us-east-2 (PRD RNF-011)."
    }
  }
}

# DNS interno para o Passo 2 (OTLP): adot.observabilidade.<prefixo>.interno:4317
resource "aws_service_discovery_private_dns_namespace" "observabilidade" {
  name = local.dominio_obs
  vpc  = local.plataforma.vpc_id
}

resource "aws_service_discovery_service" "adot" {
  name = "adot"

  dns_config {
    namespace_id   = aws_service_discovery_private_dns_namespace.observabilidade.id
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

# Role de execução: usada pelo ECS para iniciar a tarefa e ler a config do SSM.
resource "aws_iam_role" "adot_execucao" {
  name               = "${local.nome}-adot-execucao"
  assume_role_policy = local.confianca_ecs
}

resource "aws_iam_role_policy" "adot_execucao" {
  name = "iniciar-tarefa"
  role = aws_iam_role.adot_execucao.id
  policy = jsonencode({
    Version = "2012-10-17"
    Statement = [
      {
        Effect   = "Allow"
        Action   = ["logs:CreateLogStream", "logs:PutLogEvents"]
        Resource = "${aws_cloudwatch_log_group.adot.arn}:*"
      },
      {
        Effect   = "Allow"
        Action   = ["ssm:GetParameters"]
        Resource = aws_ssm_parameter.adot_config.arn
      },
    ]
  })
}

# Role da tarefa: concentra as permissões de observabilidade fora das 4 apps Java.
resource "aws_iam_role" "adot" {
  name               = "${local.nome}-adot-collector"
  assume_role_policy = local.confianca_ecs
}

resource "aws_iam_role_policy" "adot" {
  name = "coletar-e-exportar"
  role = aws_iam_role.adot.id
  policy = jsonencode({
    Version = "2012-10-17"
    Statement = [
      {
        Effect = "Allow"
        Action = [
          "logs:CreateLogGroup",
          "logs:PutLogEvents",
          "logs:CreateLogStream",
          "logs:DescribeLogStreams",
        ]
        Resource = [
          aws_cloudwatch_log_group.emf.arn,
          "${aws_cloudwatch_log_group.emf.arn}:*",
        ]
      },
      {
        Effect    = "Allow"
        Action    = ["logs:DescribeLogGroups"]
        Resource  = "*"
        Condition = { StringEquals = { "aws:RequestedRegion" = local.plataforma.regiao } }
      },
      {
        Effect = "Allow"
        Action = [
          "xray:PutTraceSegments",
          "xray:PutTelemetryRecords",
          "xray:GetSamplingRules",
          "xray:GetSamplingTargets",
          "xray:GetSamplingStatisticSummaries",
        ]
        Resource = "*"
      },
      {
        Effect = "Allow"
        Action = [
          "ecs:ListTasks",
          "ecs:DescribeTasks",
          "ecs:DescribeTaskDefinition",
          "ecs:ListServices",
          "ecs:DescribeServices",
          "ec2:DescribeInstances",
        ]
        Resource = "*"
      },
    ]
  })
}

# O deploy pelo GitHub Actions usa a role criada em infra/ecs/terraform/github.tf.
resource "aws_iam_role_policy" "github" {
  count = local.plataforma.github_role == null ? 0 : 1

  name = "deploy-adot-collector"
  role = local.plataforma.github_role
  policy = jsonencode({
    Version = "2012-10-17"
    Statement = [{
      Effect    = "Allow"
      Action    = "iam:PassRole"
      Resource  = [aws_iam_role.adot_execucao.arn, aws_iam_role.adot.arn]
      Condition = { StringEquals = { "iam:PassedToService" = "ecs-tasks.amazonaws.com" } }
    }]
  })
}
