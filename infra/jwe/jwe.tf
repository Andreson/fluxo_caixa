# Chaves RSA do JWE, uma por kid. O recurso efêmero gera um par a cada execução, mas o valor só é
# gravado na criação do segredo (secret_string_wo_version fixo). A chave privada não vai para o state.

ephemeral "tls_private_key" "jwe" {
  for_each = var.jwe_kids

  algorithm = "RSA"
  rsa_bits  = 3072
}

resource "aws_secretsmanager_secret" "jwe" {
  for_each = var.jwe_kids

  name                    = "${var.prefixo}/jwe/${each.key}"
  description             = "Chave privada RSA do JWE da core-api, kid ${each.key}"
  recovery_window_in_days = 30
}

resource "aws_secretsmanager_secret_version" "jwe" {
  for_each = var.jwe_kids

  secret_id        = aws_secretsmanager_secret.jwe[each.key].id
  secret_string_wo = ephemeral.tls_private_key.jwe[each.key].private_key_pem_pkcs8
  # Não altere: trocaria a chave mantendo o mesmo kid. Para rotacionar, crie outro kid.
  secret_string_wo_version = 1
}
