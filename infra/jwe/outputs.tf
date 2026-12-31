output "certificado_arn" {
  description = "ARN do certificado público no ACM. Aguarde o status ISSUED após criar o CNAME de validacao_dns."
  value       = aws_acm_certificate.publico.arn
}

output "validacao_dns" {
  description = "Registro CNAME que precisa ser criado manualmente no provedor DNS para validar e renovar o certificado no ACM."
  value = {
    nome  = local.validacao_dns.resource_record_name
    tipo  = local.validacao_dns.resource_record_type
    valor = local.validacao_dns.resource_record_value
  }
}

output "anotacoes_ingress" {
  description = "Anotações para o Ingress do AWS Load Balancer Controller."
  value = {
    "alb.ingress.kubernetes.io/certificate-arn"  = aws_acm_certificate.publico.arn
    "alb.ingress.kubernetes.io/listen-ports"     = jsonencode([{ HTTPS = 443 }])
    "alb.ingress.kubernetes.io/backend-protocol" = "HTTPS"
    "alb.ingress.kubernetes.io/ssl-policy"       = "ELBSecurityPolicy-TLS13-1-2-2021-06"
  }
}

output "segredos_jwe" {
  description = "Nome do segredo de cada kid no Secrets Manager. A chave não é exibida."
  value       = { for kid, s in aws_secretsmanager_secret.jwe : kid => s.name }
}
