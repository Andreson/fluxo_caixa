locals {
  arquivo_usuarios  = coalesce(var.arquivo_usuarios, "${path.module}/usuarios-iniciais.json")
  usuarios_iniciais = var.importar_usuarios_iniciais ? jsondecode(file(local.arquivo_usuarios)) : {}
}

resource "aws_cognito_user" "inicial" {
  for_each = local.usuarios_iniciais

  user_pool_id   = aws_cognito_user_pool.principal.id
  username       = each.key
  enabled        = try(each.value.enabled, true)
  message_action = "SUPPRESS"

  password           = var.definir_senha_permanente ? var.senha_temporaria_inicial : null
  temporary_password = var.definir_senha_permanente ? null : var.senha_temporaria_inicial

  attributes = {
    email               = each.value.email
    email_verified      = "true"
    given_name          = each.value.given_name
    family_name         = each.value.family_name
    preferred_username  = each.key
    "custom:empresa_id" = each.value.empresa_id
  }

  lifecycle {
    precondition {
      condition     = var.senha_temporaria_inicial != null
      error_message = "Informe senha_temporaria_inicial ao habilitar importar_usuarios_iniciais."
    }
    precondition {
      condition     = contains(keys(local.perfis), each.value.grupo)
      error_message = "O grupo do usuário precisa ser OPERADOR ou GERENTE."
    }
    precondition {
      condition     = can(regex("^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}$", each.value.empresa_id))
      error_message = "empresa_id precisa ser um UUID válido."
    }
    ignore_changes = [password, temporary_password]
  }
}

resource "aws_cognito_user_in_group" "inicial" {
  for_each = local.usuarios_iniciais

  user_pool_id = aws_cognito_user_pool.principal.id
  group_name   = aws_cognito_user_group.perfil[each.value.grupo].name
  username     = aws_cognito_user.inicial[each.key].username
}
