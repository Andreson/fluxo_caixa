# Libera o scrape Prometheus nas portas de gestão (9081-9084) e o envio OTLP (4317/4318) apenas dentro da VPC.

locals {
  portas_gestao = {
    core-api                    = 9081
    producer-outbox-relay       = 9082
    consumer-consolidation-data = 9083
    reports-api                 = 9084
  }

  regras_otlp = merge([
    for app in keys(local.portas_gestao) : {
      for porta in [4317, 4318] : "${app}-${porta}" => { app = app, porta = porta }
    }
  ]...)
}

resource "aws_security_group" "adot" {
  name        = "${local.plataforma.prefixo}-adot-collector"
  description = "Coletor ADOT (Prometheus EMF e OTLP X-Ray)"
  vpc_id      = local.plataforma.vpc_id
}

# Saída HTTPS para CloudWatch Logs EMF, X-Ray e API de descoberta do ECS (via NAT).
resource "aws_vpc_security_group_egress_rule" "adot_https" {
  security_group_id = aws_security_group.adot.id
  cidr_ipv4         = "0.0.0.0/0"
  ip_protocol       = "tcp"
  from_port         = 443
  to_port           = 443
}

resource "aws_vpc_security_group_egress_rule" "adot_para_app" {
  for_each = local.portas_gestao

  security_group_id            = aws_security_group.adot.id
  referenced_security_group_id = local.plataforma.security_groups[each.key]
  ip_protocol                  = "tcp"
  from_port                    = each.value
  to_port                      = each.value
}

resource "aws_vpc_security_group_ingress_rule" "app_do_adot" {
  for_each = local.portas_gestao

  security_group_id            = local.plataforma.security_groups[each.key]
  referenced_security_group_id = aws_security_group.adot.id
  ip_protocol                  = "tcp"
  from_port                    = each.value
  to_port                      = each.value
}

resource "aws_vpc_security_group_ingress_rule" "adot_otlp" {
  for_each = local.regras_otlp

  security_group_id            = aws_security_group.adot.id
  referenced_security_group_id = local.plataforma.security_groups[each.value.app]
  ip_protocol                  = "tcp"
  from_port                    = each.value.porta
  to_port                      = each.value.porta
}
