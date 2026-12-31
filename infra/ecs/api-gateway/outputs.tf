output "api_id" {
  description = "ID do HTTP API no API Gateway."
  value       = aws_apigatewayv2_api.principal.id
}

output "api_endpoint" {
  description = "Endereço HTTPS padrão gerado pelo API Gateway."
  value       = aws_apigatewayv2_api.principal.api_endpoint
}

output "vpc_link_id" {
  description = "ID do VPC Link conectado às subnets privadas do ECS."
  value       = aws_apigatewayv2_vpc_link.ecs.id
}

output "rotas_configuradas" {
  description = "Mapa das rotas configuradas no API Gateway e a API de destino."
  value = {
    for k, r in local.rotas : k => {
      api       = r.api
      route_key = r.route_key
    }
  }
}

output "custom_domain_target" {
  description = "Destino do registro CNAME manual quando dominio_api estiver configurado."
  value       = one(aws_apigatewayv2_domain_name.api[*].domain_name_configuration[0].target_domain_name)
}
