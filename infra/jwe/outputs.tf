output "certificado_arn" {
  description = "ARN do certificado público já validado."
  value       = aws_acm_certificate_validation.publico.certificate_arn
}

output "anotacoes_ingress" {
  description = "Anotações para o Ingress do AWS Load Balancer Controller."
  value = {
    "alb.ingress.kubernetes.io/certificate-arn"  = aws_acm_certificate_validation.publico.certificate_arn
    "alb.ingress.kubernetes.io/listen-ports"     = jsonencode([{ HTTPS = 443 }])
    "alb.ingress.kubernetes.io/backend-protocol" = "HTTPS"
    "alb.ingress.kubernetes.io/ssl-policy"       = "ELBSecurityPolicy-TLS13-1-2-2021-06"
  }
}

output "segredos_jwe" {
  description = "Nome do segredo de cada kid no Secrets Manager. A chave não é exibida."
  value       = { for kid, s in aws_secretsmanager_secret.jwe : kid => s.name }
}
