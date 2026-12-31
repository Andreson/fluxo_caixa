ephemeral "random_password" "redis" {
  length  = 48
  special = false
}

resource "aws_secretsmanager_secret" "redis" {
  count = var.criar_redis ? 1 : 0

  name        = "${local.nome}/dados/redis"
  description = "Senha do Redis, copiada para a reports-api por infra/scripts/ecs.py"
}

resource "aws_secretsmanager_secret_version" "redis" {
  count = var.criar_redis ? 1 : 0

  secret_id                = aws_secretsmanager_secret.redis[0].id
  secret_string_wo         = ephemeral.random_password.redis.result
  secret_string_wo_version = 1
}

# Lida de volta do cofre: se o apply parar no meio, a próxima execução usa a mesma senha.
ephemeral "aws_secretsmanager_secret_version" "redis" {
  count     = var.criar_redis ? 1 : 0
  secret_id = aws_secretsmanager_secret_version.redis[0].secret_id
}

resource "aws_elasticache_subnet_group" "redis" {
  count = var.criar_redis ? 1 : 0

  name       = "${local.nome}-redis"
  subnet_ids = local.plataforma.subnets
}

# Só cache: sem snapshots, porque tudo pode ser lido de novo do banco de leitura.
resource "aws_elasticache_replication_group" "redis" {
  count = var.criar_redis ? 1 : 0

  replication_group_id = "${local.nome}-redis"
  description          = "Cache dos relatorios"
  engine               = "redis"
  engine_version       = "7.1"
  parameter_group_name = "default.redis7"
  node_type            = var.redis_classe

  num_cache_clusters         = var.redis_nos
  automatic_failover_enabled = var.redis_nos > 1
  multi_az_enabled           = var.redis_nos > 1

  subnet_group_name          = aws_elasticache_subnet_group.redis[0].name
  security_group_ids         = [aws_security_group.servico["redis"].id]
  at_rest_encryption_enabled = true
  transit_encryption_enabled = true
  auth_token_wo              = ephemeral.aws_secretsmanager_secret_version.redis[0].secret_string
  auth_token_wo_version      = 1
}
