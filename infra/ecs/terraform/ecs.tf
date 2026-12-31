resource "aws_ecs_cluster" "principal" {
  name = var.prefixo

  setting {
    name  = "containerInsights"
    value = "enabled"
  }
}

resource "aws_ecs_cluster_capacity_providers" "fargate" {
  cluster_name       = aws_ecs_cluster.principal.name
  capacity_providers = ["FARGATE"]
}

resource "aws_cloudwatch_log_group" "app" {
  for_each = local.apps

  name              = "/ecs/${var.prefixo}/${each.key}"
  retention_in_days = var.retencao_logs_dias
}

resource "aws_ecr_repository" "app" {
  for_each = local.apps

  name                 = "${var.prefixo}/${each.key}"
  image_tag_mutability = "IMMUTABLE"

  image_scanning_configuration {
    scan_on_push = true
  }
}

resource "aws_ecr_lifecycle_policy" "app" {
  for_each = local.apps

  repository = aws_ecr_repository.app[each.key].name
  policy = jsonencode({
    rules = [{
      rulePriority = 1
      description  = "Manter as 30 imagens mais recentes"
      selection    = { tagStatus = "any", countType = "imageCountMoreThan", countNumber = 30 }
      action       = { type = "expire" }
    }]
  })
}

# Só o lugar dos segredos. Os valores são gravados por infra/scripts/ecs.py e nunca passam pelo state.
resource "aws_secretsmanager_secret" "app" {
  for_each = local.apps

  name        = "${var.prefixo}/ecs/${each.key}"
  description = "Senhas e certificado interno de ${each.key}"
}
