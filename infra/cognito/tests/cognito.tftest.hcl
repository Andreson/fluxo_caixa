# Roda sem conta AWS: terraform test

mock_provider "aws" {
  mock_data "aws_caller_identity" {
    defaults = { account_id = "123456789012" }
  }
  mock_resource "aws_cognito_user_pool" {
    defaults = {
      id       = "us-east-2_ABC123"
      arn      = "arn:aws:cognito-idp:us-east-2:123456789012:userpool/us-east-2_ABC123"
      endpoint = "cognito-idp.us-east-2.amazonaws.com/us-east-2_ABC123"
    }
  }
  mock_resource "aws_cognito_user_pool_client" {
    defaults = {
      id = "client123456"
    }
  }
  mock_resource "aws_lambda_function" {
    defaults = {
      arn           = "arn:aws:lambda:us-east-2:123456789012:function:fluxo-caixa-cognito-claims"
      function_name = "fluxo-caixa-cognito-claims"
    }
  }
  mock_resource "aws_iam_role" {
    defaults = {
      arn = "arn:aws:iam::123456789012:role/fluxo-caixa-cognito-claims"
    }
  }
  mock_resource "aws_cloudwatch_log_group" {
    defaults = {
      arn = "arn:aws:logs:us-east-2:123456789012:log-group:/aws/lambda/fluxo-caixa-cognito-claims"
    }
  }
}

mock_provider "archive" {
  mock_data "archive_file" {
    defaults = {
      output_path         = "claims.zip"
      output_base64sha256 = "dGVzdGU="
    }
  }
}

variables {
  origens_frontend = ["https://app.exemplo.com.br"]
}

run "cria_pool_grupos_e_cliente_web" {
  assert {
    condition     = aws_cognito_user_pool.principal.user_pool_tier == "ESSENTIALS"
    error_message = "O User Pool precisa usar o tier ESSENTIALS para Pre Token Generation V2_0 e Managed Login v2."
  }
  assert {
    condition     = aws_cognito_user_pool.principal.admin_create_user_config[0].allow_admin_create_user_only == true
    error_message = "O autocadastro deve permanecer desabilitado, como no Keycloak."
  }
  assert {
    condition     = toset(keys(aws_cognito_user_group.perfil)) == toset(["OPERADOR", "GERENTE"])
    error_message = "Os grupos devem corresponder exatamente aos perfis OPERADOR e GERENTE."
  }
  assert {
    condition     = aws_cognito_user_pool_client.web.generate_secret == false && toset(aws_cognito_user_pool_client.web.allowed_oauth_flows) == toset(["code"])
    error_message = "O cliente web precisa ser público com Authorization Code."
  }
  assert {
    condition     = toset(aws_cognito_user_pool_client.web.callback_urls) == toset(["https://app.exemplo.com.br/entrar/retorno"]) && toset(aws_cognito_user_pool_client.web.logout_urls) == toset(["https://app.exemplo.com.br/"])
    error_message = "As URLs de retorno e saída devem seguir o padrão do frontend."
  }
  assert {
    condition     = aws_cognito_user_pool_client.web.access_token_validity == 15
    error_message = "A validade do access token deve ser de 15 minutos, como no Keycloak."
  }
  assert {
    condition     = length(aws_cognito_user_pool_client.postman) == 0 && length(aws_cognito_user.inicial) == 0
    error_message = "Por padrão, não deve criar cliente postman nem usuários iniciais."
  }
  assert {
    condition     = output.idp_emissor == "https://cognito-idp.us-east-2.amazonaws.com/us-east-2_ABC123"
    error_message = "O emissor OIDC deve usar o endpoint do User Pool."
  }
}

run "importa_usuarios_iniciais_e_cliente_postman" {
  variables {
    importar_usuarios_iniciais = true
    senha_temporaria_inicial   = "FluxoCaixa#2027"
    habilitar_cliente_postman  = true
  }

  assert {
    condition     = toset(keys(aws_cognito_user.inicial)) == toset(["operador.a", "gerente.a", "operador.b", "gerente.b"])
    error_message = "Os 4 usuários de referência do Keycloak devem ser criados."
  }
  assert {
    condition     = toset(keys(aws_cognito_user_in_group.inicial)) == toset(["operador.a", "gerente.a", "operador.b", "gerente.b"])
    error_message = "Todos os 4 usuários devem ser associados ao respectivo grupo."
  }
  assert {
    condition     = aws_cognito_user.inicial["gerente.a"].attributes["custom:empresa_id"] == "11111111-1111-4111-8111-111111111111" && aws_cognito_user_in_group.inicial["gerente.a"].group_name == "GERENTE"
    error_message = "gerente.a deve pertencer à empresa A e ao grupo GERENTE."
  }
  assert {
    condition     = aws_cognito_user.inicial["operador.b"].attributes["custom:empresa_id"] == "22222222-2222-4222-8222-222222222222" && aws_cognito_user_in_group.inicial["operador.b"].group_name == "OPERADOR"
    error_message = "operador.b deve pertencer à empresa B e ao grupo OPERADOR."
  }
  assert {
    condition     = length(aws_cognito_user_pool_client.postman) == 1
    error_message = "O cliente postman deve ser criado quando habilitar_cliente_postman = true."
  }
}

run "recusa_senha_inicial_fraca" {
  command = plan
  variables {
    importar_usuarios_iniciais = true
    senha_temporaria_inicial   = "fraca"
  }
  expect_failures = [var.senha_temporaria_inicial]
}

run "recusa_origem_sem_https" {
  command = plan
  variables {
    origens_frontend = ["http://app.exemplo.com.br"]
  }
  expect_failures = [var.origens_frontend]
}

run "recusa_outra_regiao" {
  command = plan
  variables {
    regiao = "us-east-1"
  }
  expect_failures = [var.regiao]
}
