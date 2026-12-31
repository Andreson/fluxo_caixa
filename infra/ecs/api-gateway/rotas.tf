# Catálogo explícito dos endpoints das APIs Java no ECS (14 da core-api e 5 da reports-api).
# Portas internas de gestão (/actuator/*) nunca são expostas.

locals {
  rotas_negocio = {
    # core-api (/api/core -> ECS porta 8443)
    core_listar_categorias = {
      api       = "core-api"
      route_key = "GET /api/core/v1/categories"
      publica   = false
    }
    core_criar_categoria = {
      api       = "core-api"
      route_key = "POST /api/core/v1/categories"
      publica   = false
    }
    core_inativar_categoria = {
      api       = "core-api"
      route_key = "POST /api/core/v1/categories/{id}/deactivate"
      publica   = false
    }
    core_listar_meios_pagamento = {
      api       = "core-api"
      route_key = "GET /api/core/v1/payment-methods"
      publica   = false
    }
    core_criar_lancamento = {
      api       = "core-api"
      route_key = "POST /api/core/v1/transactions"
      publica   = false
    }
    core_listar_lancamentos = {
      api       = "core-api"
      route_key = "GET /api/core/v1/transactions"
      publica   = false
    }
    core_estornar_lancamento = {
      api       = "core-api"
      route_key = "POST /api/core/v1/transactions/{id}/reverse"
      publica   = false
    }
    core_listar_usuarios = {
      api       = "core-api"
      route_key = "GET /api/core/v1/users"
      publica   = false
    }
    core_criar_usuario = {
      api       = "core-api"
      route_key = "POST /api/core/v1/users"
      publica   = false
    }
    core_desabilitar_usuario = {
      api       = "core-api"
      route_key = "POST /api/core/v1/users/{userId}/disable"
      publica   = false
    }
    core_reabilitar_usuario = {
      api       = "core-api"
      route_key = "POST /api/core/v1/users/{userId}/enable"
      publica   = false
    }
    core_gerar_senha_provisoria = {
      api       = "core-api"
      route_key = "POST /api/core/v1/users/{userId}/temporary-password"
      publica   = false
    }
    core_consultar_aviso_senha = {
      api       = "core-api"
      route_key = "GET /api/core/v1/me/password-notice"
      publica   = false
    }
    core_confirmar_aviso_senha = {
      api       = "core-api"
      route_key = "DELETE /api/core/v1/me/password-notice"
      publica   = false
    }

    # reports-api (/api/reports -> ECS porta 8444)
    reports_saldo_diario = {
      api       = "reports-api"
      route_key = "GET /api/reports/v1/reports/daily-balance"
      publica   = false
    }
    reports_por_categoria = {
      api       = "reports-api"
      route_key = "GET /api/reports/v1/reports/by-category"
      publica   = false
    }
    reports_solicitar_exportacao = {
      api       = "reports-api"
      route_key = "POST /api/reports/v1/reports/export"
      publica   = false
    }
    reports_consultar_exportacao = {
      api       = "reports-api"
      route_key = "GET /api/reports/v1/reports/export/{jobId}"
      publica   = false
    }
    reports_baixar_exportacao = {
      api       = "reports-api"
      route_key = "GET /api/reports/v1/reports/export/{jobId}/download"
      publica   = false
    }
  }

  rotas_swagger = {
    core_openapi = {
      api       = "core-api"
      route_key = "GET /api/core/v3/api-docs"
      publica   = true
    }
    core_openapi_proxy = {
      api       = "core-api"
      route_key = "GET /api/core/v3/api-docs/{proxy+}"
      publica   = true
    }
    core_swagger_ui = {
      api       = "core-api"
      route_key = "GET /api/core/swagger-ui/{proxy+}"
      publica   = true
    }
    reports_openapi = {
      api       = "reports-api"
      route_key = "GET /api/reports/v3/api-docs"
      publica   = true
    }
    reports_openapi_proxy = {
      api       = "reports-api"
      route_key = "GET /api/reports/v3/api-docs/{proxy+}"
      publica   = true
    }
    reports_swagger_ui = {
      api       = "reports-api"
      route_key = "GET /api/reports/swagger-ui/{proxy+}"
      publica   = true
    }
  }

  rotas = merge(local.rotas_negocio, var.expor_swagger ? local.rotas_swagger : {})
}
