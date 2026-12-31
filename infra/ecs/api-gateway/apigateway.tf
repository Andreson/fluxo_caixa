locals {
  origens_cors = length(var.origens_cors) > 0 ? var.origens_cors : ["https://${local.plataforma.dominio}"]
  usar_jwt     = var.jwt_emissor != null
  usar_dominio = var.dominio_api != null
}

resource "aws_apigatewayv2_api" "principal" {
  name          = "${local.plataforma.prefixo}-apis"
  protocol_type = "HTTP"

  cors_configuration {
    allow_origins  = local.origens_cors
    allow_methods  = ["GET", "POST", "DELETE", "OPTIONS"]
    allow_headers  = ["Authorization", "Content-Type", "Idempotency-Key", "X-Correlation-Id", "traceparent"]
    expose_headers = ["Location", "Content-Disposition"]
    max_age        = 3600
  }
}

resource "aws_apigatewayv2_integration" "api" {
  for_each = toset(["core-api", "reports-api"])

  api_id                 = aws_apigatewayv2_api.principal.id
  description            = "Integração privada via VPC Link para ${each.key} no ECS"
  integration_type       = "HTTP_PROXY"
  integration_method     = "ANY"
  integration_uri        = local.plataforma.alb_listener
  connection_type        = "VPC_LINK"
  connection_id          = aws_apigatewayv2_vpc_link.ecs.id
  payload_format_version = "1.0"
  timeout_milliseconds   = 30000

  tls_config {
    server_name_to_verify = local.plataforma.dominio
  }
}

resource "aws_apigatewayv2_authorizer" "jwt" {
  count = local.usar_jwt ? 1 : 0

  api_id           = aws_apigatewayv2_api.principal.id
  authorizer_type  = "JWT"
  name             = "${local.plataforma.prefixo}-jwt"
  identity_sources = ["$request.header.Authorization"]

  jwt_configuration {
    issuer   = var.jwt_emissor
    audience = var.jwt_audiencias
  }

  lifecycle {
    precondition {
      condition     = length(var.jwt_audiencias) > 0
      error_message = "Informe jwt_audiencias quando jwt_emissor estiver definido."
    }
  }
}

resource "aws_apigatewayv2_route" "endpoint" {
  for_each = local.rotas

  api_id             = aws_apigatewayv2_api.principal.id
  route_key          = each.value.route_key
  target             = "integrations/${aws_apigatewayv2_integration.api[each.value.api].id}"
  authorization_type = local.usar_jwt && !each.value.publica ? "JWT" : "NONE"
  authorizer_id      = local.usar_jwt && !each.value.publica ? aws_apigatewayv2_authorizer.jwt[0].id : null
}

resource "aws_cloudwatch_log_group" "acesso" {
  name              = "/aws/apigateway/${local.plataforma.prefixo}"
  retention_in_days = var.retencao_logs_dias
}

resource "aws_apigatewayv2_stage" "padrao" {
  api_id      = aws_apigatewayv2_api.principal.id
  name        = "$default"
  auto_deploy = true

  default_route_settings {
    throttling_burst_limit = var.limite_rajada
    throttling_rate_limit  = var.limite_taxa
  }

  # Somente metadados: nunca registra query string (filtros de relatório) nem corpo (PRD §8).
  access_log_settings {
    destination_arn = aws_cloudwatch_log_group.acesso.arn
    format = jsonencode({
      requestId          = "$context.requestId"
      ip                 = "$context.identity.sourceIp"
      requestTime        = "$context.requestTime"
      httpMethod         = "$context.httpMethod"
      routeKey           = "$context.routeKey"
      status             = "$context.status"
      protocol           = "$context.protocol"
      responseLength     = "$context.responseLength"
      integrationLatency = "$context.integrationLatency"
    })
  }
}

resource "aws_apigatewayv2_domain_name" "api" {
  count = local.usar_dominio ? 1 : 0

  domain_name = var.dominio_api

  domain_name_configuration {
    certificate_arn = var.certificado_arn
    endpoint_type   = "REGIONAL"
    security_policy = "TLS_1_2"
  }

  lifecycle {
    precondition {
      condition     = var.certificado_arn != null
      error_message = "Informe certificado_arn (ACM em us-east-2) quando dominio_api estiver definido."
    }
  }
}

resource "aws_apigatewayv2_api_mapping" "api" {
  count = local.usar_dominio ? 1 : 0

  api_id      = aws_apigatewayv2_api.principal.id
  domain_name = aws_apigatewayv2_domain_name.api[0].id
  stage       = aws_apigatewayv2_stage.padrao.id
}
