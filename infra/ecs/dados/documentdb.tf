resource "aws_docdb_subnet_group" "leitura" {
  name       = "${local.nome}-documentdb"
  subnet_ids = local.plataforma.subnets
}

resource "aws_docdb_cluster" "leitura" {
  cluster_identifier = "${local.nome}-documentdb"
  engine             = "docdb"
  engine_version     = "5.0.0"

  master_username             = "administrador" # "admin" é reservado
  manage_master_user_password = true

  db_subnet_group_name   = aws_docdb_subnet_group.leitura.name
  vpc_security_group_ids = [aws_security_group.servico["documentdb"].id]
  storage_encrypted      = true # o TLS já é obrigatório no grupo de parâmetros padrão

  backup_retention_period   = var.retencao_backup_dias
  deletion_protection       = var.protecao_exclusao
  skip_final_snapshot       = false
  final_snapshot_identifier = "${local.nome}-documentdb-final"
}

resource "aws_docdb_cluster_instance" "leitura" {
  count = var.documentdb_instancias

  identifier         = "${local.nome}-documentdb-${count.index}"
  cluster_identifier = aws_docdb_cluster.leitura.id
  instance_class     = var.documentdb_classe
  ca_cert_identifier = "rds-ca-rsa2048-g1"
}
