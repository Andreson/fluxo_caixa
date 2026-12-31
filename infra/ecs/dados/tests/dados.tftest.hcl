# Roda sem conta AWS: terraform test

mock_provider "aws" {
  mock_data "aws_caller_identity" {
    defaults = { account_id = "123456789012" }
  }
  mock_resource "aws_db_instance" {
    defaults = { address = "pg.exemplo", master_user_secret = [{ secret_arn = "arn:s/pg" }] }
  }
  mock_resource "aws_docdb_cluster" {
    defaults = { endpoint = "docdb.exemplo", master_user_secret = [{ secret_arn = "arn:s/docdb" }] }
  }
  mock_resource "aws_mq_broker" {
    defaults = { instances = [{ console_url = "https://b-1.mq.exemplo:443" }] }
  }
  mock_ephemeral "aws_secretsmanager_secret_version" {
    defaults = { secret_string = "senha-simulada-com-mais-de-16" }
  }
  mock_resource "aws_iam_role" {
    defaults = { arn = "arn:aws:iam::123456789012:role/x" }
  }
}

variables {
  plataforma_arquivo = "tests/plataforma.json"
}

run "cada_app_so_alcanca_os_proprios_servicos" {
  assert {
    condition = toset(keys(aws_vpc_security_group_ingress_rule.servico)) == toset([
      "postgres-core-api", "postgres-producer-outbox-relay", "postgres-preparo",
      "documentdb-consumer-consolidation-data", "documentdb-reports-api", "documentdb-preparo",
      "rabbitmq-producer-outbox-relay", "rabbitmq-consumer-consolidation-data", "rabbitmq-preparo",
      "redis-reports-api",
    ])
    error_message = "A separação entre escrita e leitura precisa valer na rede."
  }
}

run "bancos_privados_criptografados_e_protegidos" {
  assert {
    condition = alltrue([
      aws_db_instance.postgres.storage_encrypted, !aws_db_instance.postgres.publicly_accessible,
      aws_db_instance.postgres.multi_az, aws_db_instance.postgres.deletion_protection,
      !aws_db_instance.postgres.skip_final_snapshot,
      aws_docdb_cluster.leitura.storage_encrypted, aws_docdb_cluster.leitura.deletion_protection,
      !aws_docdb_cluster.leitura.skip_final_snapshot, !aws_mq_broker.rabbitmq.publicly_accessible,
      aws_elasticache_replication_group.redis[0].transit_encryption_enabled,
    ])
    error_message = "Dados precisam de criptografia, rede privada e proteção contra exclusão."
  }
  assert {
    condition     = strcontains(output.ambiente, "RABBITMQ_HOST=b-1.mq.exemplo\n") && strcontains(output.ambiente, "OUTBOX_TYPE=SCHEDULE")
    error_message = "A saída ambiente precisa trazer só o nome do servidor."
  }
}

run "cdc_prepara_a_replicacao" {
  variables {
    cdc = true
  }
  assert {
    condition     = contains([for p in aws_db_parameter_group.postgres.parameter : p.name], "rds.logical_replication")
    error_message = "O CDC exige replicação lógica."
  }
  assert {
    condition     = strcontains(output.ambiente, "OUTBOX_TYPE=CDC")
    error_message = "O CDC exige o usuário de replicação, criado conforme OUTBOX_TYPE."
  }
}

run "github_executa_o_preparo_sem_ler_segredos" {
  assert {
    condition = alltrue(flatten([
      for s in jsondecode(aws_iam_role_policy.github[0].policy).Statement : [
        for a in s.Action : contains(["ecs:RunTask", "ecs:DescribeTasks", "iam:PassRole"], a) && s.Resource != ["*"]
      ]
    ]))
    error_message = "O GitHub só pode executar e acompanhar esta tarefa."
  }
}

run "sem_redis" {
  variables {
    criar_redis = false
  }
  assert {
    condition     = length(aws_elasticache_replication_group.redis) == 0 && strcontains(output.ambiente, "CACHE_HABILITADO=false")
    error_message = "Sem Redis, o cache precisa ficar desligado."
  }
}

run "recusa_classe_sem_rabbitmq_4" {
  command = plan
  variables {
    rabbitmq_classe = "mq.t3.micro"
  }
  expect_failures = [var.rabbitmq_classe]
}
