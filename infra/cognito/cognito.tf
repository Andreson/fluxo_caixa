data "aws_caller_identity" "atual" {}

locals {
  perfis = {
    GERENTE = {
      descricao   = "Perfil Gerente: lançamentos, estornos, saldos e relatórios"
      precedencia = 1
    }
    OPERADOR = {
      descricao   = "Perfil Operador: categorias e lançamentos"
      precedencia = 2
    }
  }

  origens         = [for u in var.origens_frontend : trimsuffix(u, "/")]
  dominio_cognito = coalesce(var.dominio_prefixo, "${var.prefixo}-${data.aws_caller_identity.atual.account_id}")
}

resource "aws_cognito_user_pool" "principal" {
  name                = var.prefixo
  user_pool_tier      = "ESSENTIALS" # Necessário para Pre Token Generation V2_0 e Managed Login v2.
  deletion_protection = var.protecao_exclusao ? "ACTIVE" : "INACTIVE"

  auto_verified_attributes = ["email"]

  username_configuration {
    case_sensitive = false
  }

  # Equivalente a registrationAllowed = false no realm do Keycloak.
  admin_create_user_config {
    allow_admin_create_user_only = true
  }

  account_recovery_setting {
    recovery_mechanism {
      name     = "verified_email"
      priority = 1
    }
  }

  password_policy {
    minimum_length                   = 12
    require_lowercase                = true
    require_uppercase                = true
    require_numbers                  = true
    require_symbols                  = true
    temporary_password_validity_days = 7
  }

  # Equivalente ao atributo de usuário empresa_id no Keycloak (UUID de 36 caracteres).
  schema {
    name                     = "empresa_id"
    attribute_data_type      = "String"
    mutable                  = true
    required                 = false
    developer_only_attribute = false

    string_attribute_constraints {
      min_length = 36
      max_length = 36
    }
  }

  lambda_config {
    pre_token_generation_config {
      lambda_arn     = aws_lambda_function.claims.arn
      lambda_version = "V2_0"
    }
  }
}

resource "aws_cognito_user_pool_domain" "principal" {
  domain                = local.dominio_cognito
  user_pool_id          = aws_cognito_user_pool.principal.id
  managed_login_version = 2
}

resource "aws_cognito_user_group" "perfil" {
  for_each = local.perfis

  user_pool_id = aws_cognito_user_pool.principal.id
  name         = each.key
  description  = each.value.descricao
  precedence   = each.value.precedencia
}

# Cliente público do frontend (Authorization Code + PKCE).
resource "aws_cognito_user_pool_client" "web" {
  name                                 = "${var.prefixo}-web"
  user_pool_id                         = aws_cognito_user_pool.principal.id
  generate_secret                      = false
  allowed_oauth_flows_user_pool_client = true
  allowed_oauth_flows                  = ["code"]
  allowed_oauth_scopes                 = ["openid", "email", "profile"]
  supported_identity_providers         = ["COGNITO"]

  callback_urls = [for u in local.origens : "${u}/entrar/retorno"]
  logout_urls   = [for u in local.origens : "${u}/"]

  explicit_auth_flows = [
    "ALLOW_REFRESH_TOKEN_AUTH",
    "ALLOW_USER_SRP_AUTH",
  ]

  prevent_user_existence_errors = "ENABLED"
  enable_token_revocation       = true

  access_token_validity  = 15
  id_token_validity      = 15
  refresh_token_validity = 60

  token_validity_units {
    access_token  = "minutes"
    id_token      = "minutes"
    refresh_token = "minutes"
  }

  read_attributes  = ["email", "email_verified", "given_name", "family_name", "preferred_username", "custom:empresa_id"]
  write_attributes = []
}

# Cliente para testes manuais (equivalente ao postman do Keycloak local). Desabilitado por padrão.
resource "aws_cognito_user_pool_client" "postman" {
  count = var.habilitar_cliente_postman ? 1 : 0

  name            = "postman"
  user_pool_id    = aws_cognito_user_pool.principal.id
  generate_secret = false

  explicit_auth_flows = [
    "ALLOW_USER_PASSWORD_AUTH",
    "ALLOW_REFRESH_TOKEN_AUTH",
  ]

  prevent_user_existence_errors = "ENABLED"
  enable_token_revocation       = true

  access_token_validity  = 15
  id_token_validity      = 15
  refresh_token_validity = 60

  token_validity_units {
    access_token  = "minutes"
    id_token      = "minutes"
    refresh_token = "minutes"
  }

  read_attributes  = ["email", "email_verified", "given_name", "family_name", "preferred_username", "custom:empresa_id"]
  write_attributes = []
}
