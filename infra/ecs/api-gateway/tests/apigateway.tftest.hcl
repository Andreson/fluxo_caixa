# Roda sem conta AWS: terraform test

mock_provider "aws" {
  mock_resource "aws_apigatewayv2_api" {
    defaults = {
      id           = "api123"
      api_endpoint = "https://api123.execute-api.us-east-2.amazonaws.com"
    }
  }
  mock_resource "aws_apigatewayv2_vpc_link" {
    defaults = {
      id = "vpclink123"
    }
  }
  mock_resource "aws_apigatewayv2_integration" {
    defaults = {
      id = "integ123"
    }
  }
  mock_resource "aws_apigatewayv2_authorizer" {
    defaults = {
      id = "auth123"
    }
  }
  mock_resource "aws_security_group" {
    defaults = {
      id = "sg-vpclink"
    }
  }
  mock_resource "aws_cloudwatch_log_group" {
    defaults = {
      arn = "arn:aws:logs:us-east-2:123456789012:log-group:/aws/apigateway/fluxo-caixa"
    }
  }
}

variables {
  plataforma_arquivo = "tests/plataforma.json"
}

run "expoe_todos_os_19_endpoints_sem_actuator" {
  assert {
    condition     = length(aws_apigatewayv2_route.endpoint) == 19
    error_message = "Devem existir exatamente os 19 endpoints de negócio (14 core-api + 5 reports-api)."
  }
  assert {
    condition     = toset(keys(aws_apigatewayv2_integration.api)) == toset(["core-api", "reports-api"])
    error_message = "As duas APIs Java devem ter integrações privadas."
  }
  assert {
    condition = alltrue([
      for i in values(aws_apigatewayv2_integration.api) :
      i.connection_type == "VPC_LINK" && i.payload_format_version == "1.0" && i.tls_config[0].server_name_to_verify == "app.exemplo.com.br"
    ])
    error_message = "As integrações devem usar VPC Link com verificação TLS SNI do domínio da plataforma."
  }
  assert {
    condition     = alltrue([for r in values(aws_apigatewayv2_route.endpoint) : !strcontains(r.route_key, "actuator") && !strcontains(r.route_key, "swagger")])
    error_message = "Actuator nunca deve ser exposto e Swagger fica desligado por padrão."
  }
  assert {
    condition     = alltrue([for r in values(aws_apigatewayv2_route.endpoint) : r.authorization_type == "NONE"])
    error_message = "Sem jwt_emissor, a validação permanece somente nas APIs Java."
  }
}

run "habilita_jwt_authorizer_e_swagger_publico" {
  variables {
    jwt_emissor    = "https://cognito-idp.us-east-2.amazonaws.com/us-east-2_ABC123"
    jwt_audiencias = ["client123"]
    expor_swagger  = true
  }

  assert {
    condition     = length(aws_apigatewayv2_route.endpoint) == 25
    error_message = "Com expor_swagger = true devem existir 25 rotas (19 de negócio + 6 de documentação)."
  }
  assert {
    condition     = length([for k, r in aws_apigatewayv2_route.endpoint : k if r.authorization_type == "JWT"]) == 19
    error_message = "Todas as 19 rotas de negócio devem exigir JWT."
  }
  assert {
    condition     = length([for k, r in aws_apigatewayv2_route.endpoint : k if r.authorization_type == "NONE"]) == 6
    error_message = "As 6 rotas de Swagger devem permanecer públicas."
  }
}

run "vpc_link_usa_subnets_privadas_e_sg_restrito" {
  assert {
    condition     = toset(aws_apigatewayv2_vpc_link.ecs.subnet_ids) == toset(["subnet-a", "subnet-b"])
    error_message = "O VPC Link deve usar as subnets privadas da plataforma."
  }
  assert {
    condition     = aws_vpc_security_group_egress_rule.vpc_link_alb.referenced_security_group_id == "sg-alb" && aws_vpc_security_group_egress_rule.vpc_link_alb.from_port == 443 && aws_vpc_security_group_egress_rule.vpc_link_alb.to_port == 443
    error_message = "A saída do VPC Link deve alcançar apenas a porta 443 do ALB."
  }
}

run "recusa_certificado_fora_de_us_east_2" {
  command = plan
  variables {
    dominio_api     = "api.exemplo.com.br"
    certificado_arn = "arn:aws:acm:us-east-1:123456789012:certificate/abc"
  }
  expect_failures = [var.certificado_arn]
}
