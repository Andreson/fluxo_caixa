resource "aws_db_subnet_group" "postgres" {
  name       = "${local.nome}-postgres"
  subnet_ids = local.plataforma.subnets
}

resource "aws_db_parameter_group" "postgres" {
  name_prefix = "${local.nome}-postgres-"
  family      = "postgres17"

  parameter {
    name  = "rds.force_ssl"
    value = "1"
  }

  # Um slot e um wal_sender por instância do relay, em dobro nas atualizações graduais, mais a
  # réplica do Multi-AZ. O limite impede que um leitor lento encha o disco (em MB).
  dynamic "parameter" {
    for_each = var.cdc ? {
      "rds.logical_replication" = "1"
      "max_replication_slots"   = "20"
      "max_wal_senders"         = "25"
      "max_slot_wal_keep_size"  = "1024"
    } : {}

    content {
      name         = parameter.key
      value        = parameter.value
      apply_method = "pending-reboot"
    }
  }

  lifecycle {
    create_before_destroy = true
  }
}

resource "aws_db_instance" "postgres" {
  identifier     = "${local.nome}-postgres"
  engine         = "postgres"
  engine_version = "17"
  instance_class = var.postgres_classe
  multi_az       = var.postgres_multi_az

  storage_type          = "gp3"
  storage_encrypted     = true
  allocated_storage     = var.postgres_armazenamento_gb
  max_allocated_storage = var.postgres_armazenamento_gb * 4

  username                    = "postgres"
  manage_master_user_password = true # gerada e trocada pelo RDS, no Secrets Manager

  db_subnet_group_name   = aws_db_subnet_group.postgres.name
  vpc_security_group_ids = [aws_security_group.servico["postgres"].id]
  parameter_group_name   = aws_db_parameter_group.postgres.name
  publicly_accessible    = false
  ca_cert_identifier     = "rds-ca-rsa2048-g1"

  backup_retention_period   = var.retencao_backup_dias
  copy_tags_to_snapshot     = true
  deletion_protection       = var.protecao_exclusao
  skip_final_snapshot       = false
  final_snapshot_identifier = "${local.nome}-postgres-final"
}
