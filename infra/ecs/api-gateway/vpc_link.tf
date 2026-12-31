# VPC Link privado para o API Gateway alcançar o listener HTTPS do ALB nas subnets privadas.

resource "aws_security_group" "vpc_link" {
  name        = "${local.plataforma.prefixo}-apigw-vpc-link"
  description = "Saida do VPC Link do API Gateway para o ALB"
  vpc_id      = local.plataforma.vpc_id
}

resource "aws_vpc_security_group_egress_rule" "vpc_link_alb" {
  security_group_id            = aws_security_group.vpc_link.id
  referenced_security_group_id = local.plataforma.alb_security_group
  ip_protocol                  = "tcp"
  from_port                    = 443
  to_port                      = 443
}

resource "aws_vpc_security_group_ingress_rule" "alb_de_vpc_link" {
  security_group_id            = local.plataforma.alb_security_group
  referenced_security_group_id = aws_security_group.vpc_link.id
  ip_protocol                  = "tcp"
  from_port                    = 443
  to_port                      = 443
}

resource "aws_apigatewayv2_vpc_link" "ecs" {
  name               = "${local.plataforma.prefixo}-ecs"
  subnet_ids         = local.plataforma.subnets
  security_group_ids = [aws_security_group.vpc_link.id]

  lifecycle {
    precondition {
      condition     = local.plataforma.regiao == "us-east-2"
      error_message = "Toda a infraestrutura fica em us-east-2 (PRD RNF-011)."
    }
  }
}
