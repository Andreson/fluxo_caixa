# O Amazon MQ não aceita senha write-only, então a inicial fica no state. Ela só vale até a tarefa de
# preparo trocá-la pela definitiva, que existe apenas no Secrets Manager.
resource "random_password" "rabbitmq_inicial" {
  length  = 32
  special = false
}

ephemeral "random_password" "rabbitmq" {
  length  = 32
  special = false
}

resource "aws_secretsmanager_secret" "rabbitmq" {
  name        = "${local.nome}/dados/rabbitmq-admin"
  description = "Administrador do RabbitMQ; as aplicacoes usam os proprios usuarios"
}

resource "aws_secretsmanager_secret_version" "rabbitmq" {
  secret_id = aws_secretsmanager_secret.rabbitmq.id
  secret_string_wo = jsonencode({
    inicial    = random_password.rabbitmq_inicial.result
    definitiva = ephemeral.random_password.rabbitmq.result
  })
  secret_string_wo_version = 1 # não altere: o administrador ficaria sem acesso
}

resource "aws_mq_broker" "rabbitmq" {
  broker_name                = "${local.nome}-rabbitmq"
  engine_type                = "RabbitMQ"
  engine_version             = "4.3"
  auto_minor_version_upgrade = true
  host_instance_type         = var.rabbitmq_classe
  deployment_mode            = var.rabbitmq_cluster ? "CLUSTER_MULTI_AZ" : "SINGLE_INSTANCE"
  subnet_ids                 = var.rabbitmq_cluster ? local.plataforma.subnets : [local.plataforma.subnets[0]]
  security_groups            = [aws_security_group.servico["rabbitmq"].id]
  publicly_accessible        = false

  user {
    username = "administrador"
    password = random_password.rabbitmq_inicial.result
  }

  lifecycle {
    ignore_changes = [user]
  }
}
