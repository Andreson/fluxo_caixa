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

# Estes registros precisam continuar existindo: a renovação automática depende deles.
resource "aws_route53_record" "validacao" {
  for_each = {
    for o in aws_acm_certificate.publico.domain_validation_options : o.domain_name => o
  }

  zone_id         = data.aws_route53_zone.publica.zone_id
  name            = each.value.resource_record_name
  type            = each.value.resource_record_type
  records         = [each.value.resource_record_value]
  ttl             = 300
  allow_overwrite = true
}

resource "aws_acm_certificate_validation" "publico" {
  certificate_arn         = aws_acm_certificate.publico.arn
  validation_record_fqdns = [for r in aws_route53_record.validacao : r.fqdn]
}
