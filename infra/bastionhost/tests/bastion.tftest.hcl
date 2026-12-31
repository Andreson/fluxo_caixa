# Roda sem conta AWS: terraform test

mock_provider "aws" {
  mock_resource "aws_instance" {
    defaults = { id = "i-0123456789abcdef0", arn = "arn:aws:ec2:us-east-2:123456789012:instance/i-0123456789abcdef0" }
  }
}

variables {
  plataforma_arquivo = "tests/plataforma.json"
}

run "maquina_fechada_para_a_internet" {
  assert {
    condition = (!aws_instance.bastion.associate_public_ip_address
    && aws_instance.bastion.metadata_options[0].http_tokens == "required" && aws_instance.bastion.root_block_device[0].encrypted)
    error_message = "A ponte não pode ter IP público, e o disco precisa de criptografia."
  }
  assert {
    condition     = alltrue([for r in aws_vpc_security_group_ingress_rule.banco : r.cidr_ipv4 == null && r.security_group_id != aws_security_group.bastion.id])
    error_message = "A ponte não recebe conexões, e os bancos só aceitam a ponte pelo grupo dela."
  }
}

run "alcanca_so_postgres_e_mongo" {
  assert {
    condition = ({ for n, r in aws_vpc_security_group_egress_rule.banco : n => r.from_port } == { mongo = 27017, postgres = 5432 }
    && aws_vpc_security_group_egress_rule.session_manager.from_port == 443)
    error_message = "A ponte só alcança os dois bancos e o Session Manager."
  }
}

run "politica_do_usuario_vale_so_para_a_ponte" {
  assert {
    condition = (one([
      for s in jsondecode(file("politica-usuario.json")).Statement : s.Condition.StringEquals["ssm:resourceTag/Name"] if s.Sid == "AbrirTunelSoNaPonte"
      ]) == aws_instance.bastion.tags.Name
    && endswith(jsondecode(file("politica-usuario.json")).Statement[1].Resource, "role/${aws_iam_role.bastion.name}"))
    error_message = "A política precisa citar os mesmos nomes criados pelo Terraform."
  }
}
