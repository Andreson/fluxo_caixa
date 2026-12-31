output "user_pool_id" {
  description = "ID do User Pool do Cognito."
  value       = aws_cognito_user_pool.principal.id
}

output "user_pool_arn" {
  description = "ARN do User Pool do Cognito."
  value       = aws_cognito_user_pool.principal.arn
}

output "idp_emissor" {
  description = "Emissor OIDC (issuer) para IDP_EMISSOR e VITE_OIDC_AUTHORITY."
  value       = "https://${aws_cognito_user_pool.principal.endpoint}"
}

output "idp_jwks_uri" {
  description = "Endereço das chaves públicas (JWKS) para IDP_JWKS_URI."
  value       = "https://${aws_cognito_user_pool.principal.endpoint}/.well-known/jwks.json"
}

output "frontend_client_id" {
  description = "Client ID gerado para o frontend (VITE_OIDC_CLIENT_ID)."
  value       = aws_cognito_user_pool_client.web.id
}

output "postman_client_id" {
  description = "Client ID do cliente postman (quando habilitar_cliente_postman = true)."
  value       = one(aws_cognito_user_pool_client.postman[*].id)
}

output "login_url" {
  description = "URL base do Managed Login do Cognito."
  value       = "https://${aws_cognito_user_pool_domain.principal.domain}.auth.${var.regiao}.amazoncognito.com"
}

output "ambiente" {
  description = "Trecho pronto para colar em infra/ecs/ambiente.env."
  value       = <<-EOT
    IDP_EMISSOR=https://${aws_cognito_user_pool.principal.endpoint}
    IDP_JWKS_URI=https://${aws_cognito_user_pool.principal.endpoint}/.well-known/jwks.json
  EOT
}
