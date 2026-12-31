data "aws_availability_zones" "disponiveis" {
  state = "available"

  filter {
    name   = "opt-in-status"
    values = ["opt-in-not-required"]
  }
}

locals {
  zonas = { for i in range(2) : tostring(i) => data.aws_availability_zones.disponiveis.names[i] }
  nats  = var.nat_por_zona ? local.zonas : { "0" = local.zonas["0"] }
}

resource "aws_vpc" "principal" {
  cidr_block           = var.cidr
  enable_dns_support   = true
  enable_dns_hostnames = true
  tags                 = { Name = var.prefixo }
}

resource "aws_internet_gateway" "principal" {
  vpc_id = aws_vpc.principal.id
  tags   = { Name = var.prefixo }
}

# Públicas: só o ALB e os NATs. As tarefas ficam nas privadas, sem IP público.
resource "aws_subnet" "publica" {
  for_each = local.zonas

  vpc_id            = aws_vpc.principal.id
  availability_zone = each.value
  cidr_block        = cidrsubnet(var.cidr, 4, tonumber(each.key))
  tags              = { Name = "${var.prefixo}-publica-${each.value}" }
}

resource "aws_subnet" "privada" {
  for_each = local.zonas

  vpc_id            = aws_vpc.principal.id
  availability_zone = each.value
  cidr_block        = cidrsubnet(var.cidr, 4, tonumber(each.key) + 8)
  tags              = { Name = "${var.prefixo}-privada-${each.value}" }
}

resource "aws_eip" "nat" {
  for_each = local.nats

  domain     = "vpc"
  tags       = { Name = "${var.prefixo}-nat-${each.value}" }
  depends_on = [aws_internet_gateway.principal]
}

resource "aws_nat_gateway" "principal" {
  for_each = local.nats

  subnet_id     = aws_subnet.publica[each.key].id
  allocation_id = aws_eip.nat[each.key].id
  tags          = { Name = "${var.prefixo}-${each.value}" }
}

resource "aws_route_table" "publica" {
  vpc_id = aws_vpc.principal.id
  tags   = { Name = "${var.prefixo}-publica" }

  route {
    cidr_block = "0.0.0.0/0"
    gateway_id = aws_internet_gateway.principal.id
  }
}

resource "aws_route_table_association" "publica" {
  for_each = local.zonas

  subnet_id      = aws_subnet.publica[each.key].id
  route_table_id = aws_route_table.publica.id
}

resource "aws_route_table" "privada" {
  for_each = local.zonas

  vpc_id = aws_vpc.principal.id
  tags   = { Name = "${var.prefixo}-privada-${each.value}" }

  route {
    cidr_block     = "0.0.0.0/0"
    nat_gateway_id = aws_nat_gateway.principal[var.nat_por_zona ? each.key : "0"].id
  }
}

resource "aws_route_table_association" "privada" {
  for_each = local.zonas

  subnet_id      = aws_subnet.privada[each.key].id
  route_table_id = aws_route_table.privada[each.key].id
}

# Gratuito: as camadas das imagens (ECR) e as exportações não passam pelo NAT.
resource "aws_vpc_endpoint" "s3" {
  vpc_id            = aws_vpc.principal.id
  service_name      = "com.amazonaws.${var.regiao}.s3"
  vpc_endpoint_type = "Gateway"
  route_table_ids   = [for t in aws_route_table.privada : t.id]
  tags              = { Name = "${var.prefixo}-s3" }
}

resource "aws_security_group" "alb" {
  name        = "${var.prefixo}-alb"
  description = "Entrada publica do sistema"
  vpc_id      = aws_vpc.principal.id
}

resource "aws_vpc_security_group_ingress_rule" "alb" {
  for_each = { http = 80, https = 443 } # a 80 só redireciona

  security_group_id = aws_security_group.alb.id
  cidr_ipv4         = "0.0.0.0/0"
  ip_protocol       = "tcp"
  from_port         = each.value
  to_port           = each.value
}

resource "aws_vpc_security_group_egress_rule" "alb" {
  for_each = local.portas_alb

  security_group_id            = aws_security_group.alb.id
  referenced_security_group_id = aws_security_group.app[each.value.app].id
  ip_protocol                  = "tcp"
  from_port                    = each.value.porta
  to_port                      = each.value.porta
}

# Um grupo por aplicação, para que cada banco libere só quem pode usá-lo.
resource "aws_security_group" "app" {
  for_each = local.apps

  name        = "${var.prefixo}-${each.key}"
  description = "Tarefas de ${each.key}"
  vpc_id      = aws_vpc.principal.id
}

resource "aws_vpc_security_group_ingress_rule" "app" {
  for_each = local.portas_alb

  security_group_id            = aws_security_group.app[each.value.app].id
  referenced_security_group_id = aws_security_group.alb.id
  ip_protocol                  = "tcp"
  from_port                    = each.value.porta
  to_port                      = each.value.porta
}

resource "aws_vpc_security_group_egress_rule" "app" {
  for_each = local.apps

  security_group_id = aws_security_group.app[each.key].id
  cidr_ipv4         = "0.0.0.0/0"
  ip_protocol       = "-1"
}
