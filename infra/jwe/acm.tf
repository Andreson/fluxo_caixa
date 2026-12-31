# Certificado público do ALB: emitido e renovado pelo ACM, com validação por DNS.
# O CNAME de validação é exibido na saída validacao_dns para ser criado manualmente no provedor DNS.

resource "aws_acm_certificate" "publico" {
  domain_name       = var.dominio
  validation_method = "DNS"

  lifecycle {
    create_before_destroy = true
  }
}

locals {
  validacao_dns = one(aws_acm_certificate.publico.domain_validation_options)
}
