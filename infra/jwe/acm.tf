# Certificado público do ALB: emitido e renovado pelo ACM, com validação por DNS.

data "aws_route53_zone" "publica" {
  name         = var.zona_route53
  private_zone = false
}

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

# Este registro precisa continuar existindo: a renovação automática depende dele.
resource "aws_route53_record" "validacao" {
  zone_id         = data.aws_route53_zone.publica.zone_id
  name            = local.validacao_dns.resource_record_name
  type            = local.validacao_dns.resource_record_type
  records         = [local.validacao_dns.resource_record_value]
  ttl             = 300
  allow_overwrite = true
}

resource "aws_acm_certificate_validation" "publico" {
  certificate_arn         = aws_acm_certificate.publico.arn
  validation_record_fqdns = [aws_route53_record.validacao.fqdn]
}
