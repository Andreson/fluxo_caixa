# Ponte para acessar os bancos da homologação pela máquina local, por túnel do Session Manager.
# Não tem IP público, chave SSH nem porta de entrada: a própria máquina abre a conexão com a AWS.
locals {
  plataforma = jsondecode(file("${path.module}/${var.plataforma_arquivo}"))
  nome       = "${local.plataforma.prefixo}-bastion"
  bancos     = { postgres = 5432, mongo = 27017 }
}

data "aws_ami" "al2023" {
  most_recent = true
  owners      = ["amazon"]

  # A versão "minimal" fica de fora: não traz o agente do Session Manager.
  filter {
    name   = "name"
    values = ["al2023-ami-2023.*-arm64"]
  }
}

# Criados por infra/ecs/conteineres.
data "aws_security_group" "banco" {
  for_each = local.bancos

  name   = "${local.plataforma.prefixo}-conteiner-${each.key}"
  vpc_id = local.plataforma.vpc_id
}

# --- Rede ---

resource "aws_security_group" "bastion" {
  name        = local.nome
  description = "Ponte para os bancos, sem nenhuma entrada"
  vpc_id      = local.plataforma.vpc_id
}

resource "aws_vpc_security_group_egress_rule" "session_manager" {
  security_group_id = aws_security_group.bastion.id
  description       = "Session Manager, pelo NAT"
  cidr_ipv4         = "0.0.0.0/0"
  ip_protocol       = "tcp"
  from_port         = 443
  to_port           = 443
}

resource "aws_vpc_security_group_egress_rule" "banco" {
  for_each = local.bancos

  security_group_id            = aws_security_group.bastion.id
  description                  = "Conexao com ${each.key}"
  referenced_security_group_id = data.aws_security_group.banco[each.key].id
  ip_protocol                  = "tcp"
  from_port                    = each.value
  to_port                      = each.value
}

resource "aws_vpc_security_group_ingress_rule" "banco" {
  for_each = local.bancos

  security_group_id            = data.aws_security_group.banco[each.key].id
  description                  = "Ponte de acesso"
  referenced_security_group_id = aws_security_group.bastion.id
  ip_protocol                  = "tcp"
  from_port                    = each.value
  to_port                      = each.value
}

# --- Máquina ---

resource "aws_iam_role" "bastion" {
  name = local.nome
  assume_role_policy = jsonencode({
    Version = "2012-10-17"
    Statement = [{
      Effect    = "Allow"
      Action    = "sts:AssumeRole"
      Principal = { Service = "ec2.amazonaws.com" }
    }]
  })
}

# Só o que o agente usa para abrir sessões. A política pronta da AWS também permite ler parâmetros da conta.
resource "aws_iam_role_policy" "session_manager" {
  name = "session-manager"
  role = aws_iam_role.bastion.id
  policy = jsonencode({
    Version = "2012-10-17"
    Statement = [{
      Effect = "Allow"
      Action = [
        "ssm:UpdateInstanceInformation",
        "ssmmessages:CreateControlChannel", "ssmmessages:CreateDataChannel",
        "ssmmessages:OpenControlChannel", "ssmmessages:OpenDataChannel",
      ]
      Resource = "*"
    }]
  })
}

resource "aws_iam_instance_profile" "bastion" {
  name = local.nome
  role = aws_iam_role.bastion.name
}

resource "aws_instance" "bastion" {
  ami                         = data.aws_ami.al2023.id
  instance_type               = var.tipo
  subnet_id                   = local.plataforma.subnets[0]
  vpc_security_group_ids      = [aws_security_group.bastion.id]
  iam_instance_profile        = aws_iam_instance_profile.bastion.name
  associate_public_ip_address = false

  metadata_options {
    http_tokens                 = "required"
    http_put_response_hop_limit = 1
  }

  root_block_device {
    volume_type = "gp3"
    volume_size = 8
    encrypted   = true
  }

  tags        = { Name = local.nome }
  volume_tags = { Name = local.nome, Projeto = local.plataforma.prefixo, GerenciadoPor = "terraform" }

  # Uma imagem nova da Amazon não recria a máquina. Para atualizar: terraform apply -replace=aws_instance.bastion
  lifecycle {
    ignore_changes = [ami]
  }

  depends_on = [aws_iam_role_policy.session_manager, aws_vpc_security_group_egress_rule.session_manager]
}
