# Arquivos exportados. Nada aqui é público: o CSV sai pela reports-api e o PDF, por link temporário (research D8).
resource "aws_s3_bucket" "exportacoes" {
  bucket = "${var.prefixo}-exportacoes-${data.aws_caller_identity.atual.account_id}"
}

resource "aws_s3_bucket_public_access_block" "exportacoes" {
  bucket                  = aws_s3_bucket.exportacoes.id
  block_public_acls       = true
  block_public_policy     = true
  ignore_public_acls      = true
  restrict_public_buckets = true
}

# A reports-api apaga os arquivos vencidos; isto cobre os que sobrarem se ela parar no meio.
resource "aws_s3_bucket_lifecycle_configuration" "exportacoes" {
  bucket = aws_s3_bucket.exportacoes.id

  rule {
    id     = "apagar-vencidos"
    status = "Enabled"
    filter {}

    expiration {
      days = 1
    }

    abort_incomplete_multipart_upload {
      days_after_initiation = 1
    }
  }
}

resource "aws_s3_bucket_policy" "exportacoes" {
  bucket     = aws_s3_bucket.exportacoes.id
  depends_on = [aws_s3_bucket_public_access_block.exportacoes]
  policy = jsonencode({
    Version = "2012-10-17"
    Statement = [
      {
        Sid       = "SomenteTls"
        Effect    = "Deny"
        Principal = "*"
        Action    = "s3:*"
        Resource  = [aws_s3_bucket.exportacoes.arn, "${aws_s3_bucket.exportacoes.arn}/*"]
        Condition = { Bool = { "aws:SecureTransport" = "false" } }
      },
      # Mesmo que a aplicação erre a duração, nenhum link funciona por mais de 15 minutos.
      {
        Sid       = "LinkDeAte15Minutos"
        Effect    = "Deny"
        Principal = "*"
        Action    = "s3:GetObject"
        Resource  = "${aws_s3_bucket.exportacoes.arn}/*"
        Condition = { NumericGreaterThan = { "s3:signatureAge" = "900000" } }
      },
    ]
  })
}
