data "aws_caller_identity" "atual" {}

locals {
  conta                = data.aws_caller_identity.atual.account_id
  bucket_image_profile = "${var.prefixo}-${var.sufixo_bucket_image_profile}-${local.conta}"
}

# --- Bucket: image_profile (fotos de perfil — core-api, spec 004) ---

resource "aws_s3_bucket" "image_profile" {
  bucket        = local.bucket_image_profile
  force_destroy = !var.protecao_exclusao

  tags = {
    Name      = local.bucket_image_profile
    Recurso   = "image_profile"
    Aplicacao = "core-api"
  }
}

resource "aws_s3_bucket_ownership_controls" "image_profile" {
  bucket = aws_s3_bucket.image_profile.id

  rule {
    object_ownership = "BucketOwnerEnforced"
  }
}

resource "aws_s3_bucket_public_access_block" "image_profile" {
  bucket                  = aws_s3_bucket.image_profile.id
  block_public_acls       = true
  block_public_policy     = true
  ignore_public_acls      = true
  restrict_public_buckets = true
}

resource "aws_s3_bucket_server_side_encryption_configuration" "image_profile" {
  bucket = aws_s3_bucket.image_profile.id

  rule {
    bucket_key_enabled = var.kms_key_arn != null

    apply_server_side_encryption_by_default {
      sse_algorithm     = var.kms_key_arn != null ? "aws:kms" : "AES256"
      kms_master_key_id = var.kms_key_arn
    }
  }
}

# Mantido desligado por padrão para garantir purga real em até 24h (spec 004 FR-018).
resource "aws_s3_bucket_versioning" "image_profile" {
  count  = var.versionamento_image_profile ? 1 : 0
  bucket = aws_s3_bucket.image_profile.id

  versioning_configuration {
    status = "Enabled"
  }
}

# Permite upload direto pelo navegador via URL pré-assinada apenas das origens HTTPS configuradas.
resource "aws_s3_bucket_cors_configuration" "image_profile" {
  bucket = aws_s3_bucket.image_profile.id

  cors_rule {
    allowed_origins = var.origens_cors
    allowed_methods = ["PUT", "GET", "HEAD"]
    allowed_headers = [
      "Content-Type",
      "Content-Length",
      "Content-MD5",
      "x-amz-checksum-sha256",
      "x-amz-server-side-encryption",
    ]
    expose_headers  = ["ETag"]
    max_age_seconds = var.validade_upload_image_profile_segundos
  }
}

resource "aws_s3_bucket_lifecycle_configuration" "image_profile" {
  bucket = aws_s3_bucket.image_profile.id

  # Fotos enviadas sem confirmação ficam em pendentes/ e são apagadas automaticamente em 24h.
  rule {
    id     = "apagar-uploads-pendentes"
    status = "Enabled"

    filter {
      prefix = "pendentes/"
    }

    expiration {
      days = var.retencao_pendentes_image_profile_dias
    }
  }

  rule {
    id     = "abortar-uploads-incompletos"
    status = "Enabled"
    filter {}

    abort_incomplete_multipart_upload {
      days_after_initiation = 1
    }
  }

  dynamic "rule" {
    for_each = var.versionamento_image_profile ? [1] : []

    content {
      id     = "apagar-versoes-antigas"
      status = "Enabled"
      filter {}

      noncurrent_version_expiration {
        noncurrent_days = 1
      }
    }
  }
}

resource "aws_s3_bucket_policy" "image_profile" {
  bucket     = aws_s3_bucket.image_profile.id
  depends_on = [aws_s3_bucket_public_access_block.image_profile]

  policy = jsonencode({
    Version = "2012-10-17"
    Statement = [
      {
        Sid       = "SomenteTls"
        Effect    = "Deny"
        Principal = "*"
        Action    = "s3:*"
        Resource  = [aws_s3_bucket.image_profile.arn, "${aws_s3_bucket.image_profile.arn}/*"]
        Condition = { Bool = { "aws:SecureTransport" = "false" } }
      },
      # Spec 004 FR-015: URL pré-assinada de upload válida por até 5 minutos.
      {
        Sid       = "UploadPresignAteLimite"
        Effect    = "Deny"
        Principal = "*"
        Action    = "s3:PutObject"
        Resource  = "${aws_s3_bucket.image_profile.arn}/*"
        Condition = { NumericGreaterThan = { "s3:signatureAge" = tostring(var.validade_upload_image_profile_segundos * 1000) } }
      },
      # Spec 004 FR-021: fotos nunca são públicas; leitura via URL pré-assinada de curta duração.
      {
        Sid       = "LeituraPresignAteLimite"
        Effect    = "Deny"
        Principal = "*"
        Action    = "s3:GetObject"
        Resource  = "${aws_s3_bucket.image_profile.arn}/*"
        Condition = { NumericGreaterThan = { "s3:signatureAge" = tostring(var.validade_leitura_image_profile_segundos * 1000) } }
      },
    ]
  })
}
