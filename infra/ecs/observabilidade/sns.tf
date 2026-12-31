resource "aws_sns_topic" "critico" {
  name              = "${local.nome}-alertas-criticos"
  kms_master_key_id = "alias/aws/sns"
}

resource "aws_sns_topic" "aviso" {
  name              = "${local.nome}-alertas-aviso"
  kms_master_key_id = "alias/aws/sns"
}

resource "aws_sns_topic_policy" "alertas" {
  for_each = {
    critico = aws_sns_topic.critico.arn
    aviso   = aws_sns_topic.aviso.arn
  }

  arn = each.value
  policy = jsonencode({
    Version = "2012-10-17"
    Statement = [
      {
        Sid       = "PermitirPublicacaoCloudWatch"
        Effect    = "Allow"
        Principal = { Service = "cloudwatch.amazonaws.com" }
        Action    = "sns:Publish"
        Resource  = each.value
        Condition = {
          StringEquals = {
            "aws:SourceAccount" = local.conta
          }
        }
      },
      {
        Sid       = "ExigirTls"
        Effect    = "Deny"
        Principal = "*"
        Action    = "sns:Publish"
        Resource  = each.value
        Condition = {
          Bool = {
            "aws:SecureTransport" = "false"
          }
        }
      },
    ]
  })
}

resource "aws_sns_topic_subscription" "email_critico" {
  for_each = toset(var.emails_alerta_critico)

  topic_arn = aws_sns_topic.critico.arn
  protocol  = "email"
  endpoint  = each.value
}

resource "aws_sns_topic_subscription" "email_aviso" {
  for_each = toset(var.emails_alerta_aviso)

  topic_arn = aws_sns_topic.aviso.arn
  protocol  = "email"
  endpoint  = each.value
}

resource "aws_sns_topic_subscription" "webhook_critico" {
  count = var.webhook_alerta_critico != "" ? 1 : 0

  topic_arn = aws_sns_topic.critico.arn
  protocol  = "https"
  endpoint  = var.webhook_alerta_critico
}
