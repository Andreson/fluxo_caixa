output "ambiente" {
  description = "Linhas para infra/ecs/ambiente.env."
  value       = <<-FIM
    POSTGRES_HOST=${aws_db_instance.postgres.address}
    RABBITMQ_HOST=${local.rabbitmq_host}
    REDIS_HOST=${try(aws_elasticache_replication_group.redis[0].primary_endpoint_address, "")}
    CACHE_HABILITADO=${var.criar_redis}
    MONGO_CA=rds-${local.plataforma.regiao}.pem
    OUTBOX_TYPE=${var.cdc ? "CDC" : "SCHEDULE"}
  FIM
}

output "preparo" {
  description = "Valores lidos por infra/scripts/ecs.py em \"segredos --dados\" e \"preparar-dados\"."
  value = {
    EXECUTION_ROLE_ARN   = aws_iam_role.preparo.arn
    SECURITY_GROUP       = aws_security_group.preparo.id
    LOG_GROUP            = aws_cloudwatch_log_group.preparo.name
    MONGO_HOST           = aws_docdb_cluster.leitura.endpoint
    RABBITMQ_URL         = local.rabbitmq_url
    ADMIN_POSTGRES_ARN   = local.admin_pg
    ADMIN_DOCUMENTDB_ARN = local.admin_docdb
    ADMIN_RABBITMQ_ARN   = local.admin_mq
    REDIS_SEGREDO_ARN    = try(aws_secretsmanager_secret.redis[0].arn, null)
  }
}
