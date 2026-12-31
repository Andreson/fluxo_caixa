output "url" {
  description = "Endereço do sistema."
  value       = "https://${var.dominio}"
}

output "alb_dns_name" {
  description = "Endereço DNS do ALB para configurar manualmente o CNAME do domínio no provedor DNS."
  value       = aws_lb.principal.dns_name
}

output "vpc_id" {
  description = "VPC em que os bancos e a mensageria devem ficar."
  value       = aws_vpc.principal.id
}

output "subnets_privadas" {
  description = "Sub-redes das tarefas; também servem para os bancos."
  value       = [for s in aws_subnet.privada : s.id]
}

output "security_groups" {
  description = "Grupo de cada aplicação, para liberar a entrada nos bancos."
  value       = { for nome, g in aws_security_group.app : nome => g.id }
}

output "deploy" {
  description = "Valores lidos por infra/scripts/ecs.py."
  value = {
    REGIAO    = var.regiao
    CLUSTER   = aws_ecs_cluster.principal.name
    PREFIXO   = var.prefixo
    SUBNET_A  = aws_subnet.privada["0"].id
    SUBNET_B  = aws_subnet.privada["1"].id
    S3_BUCKET = aws_s3_bucket.exportacoes.bucket
    apps = {
      for nome, app in local.apps : nome => {
        REPOSITORIO        = aws_ecr_repository.app[nome].repository_url
        EXECUTION_ROLE_ARN = aws_iam_role.execucao[nome].arn
        TASK_ROLE_ARN      = nome == "reports-api" ? aws_iam_role.reports_api.arn : null
        SEGREDO_ARN        = aws_secretsmanager_secret.app[nome].arn
        LOG_GROUP          = aws_cloudwatch_log_group.app[nome].name
        SECURITY_GROUP     = aws_security_group.app[nome].id
        TARGET_GROUP_ARN   = app.entrada == null ? null : aws_lb_target_group.app[nome].arn
      }
    }
  }

  # O ECS recusa um serviço cujo target group ainda não está ligado a um listener.
  depends_on = [aws_lb_listener_rule.api, aws_lb_listener.https, aws_iam_role_policy.execucao]
}

output "dados" {
  description = "Valores lidos por infra/ecs/dados e infra/ecs/conteineres; grave em plataforma.json na pasta usada."
  value = {
    regiao          = var.regiao
    prefixo         = var.prefixo
    vpc_id          = aws_vpc.principal.id
    subnets         = [for s in aws_subnet.privada : s.id]
    security_groups = { for nome, g in aws_security_group.app : nome => g.id }
    segredos        = { for nome, s in aws_secretsmanager_secret.app : nome => s.arn }
    cluster_arn     = aws_ecs_cluster.principal.arn
    github_role     = one(aws_iam_role.github[*].name)

    # Só para infra/ecs/conteineres.
    dominio            = var.dominio
    alb_listener       = aws_lb_listener.https.arn
    alb_security_group = aws_security_group.alb.id
  }
}
