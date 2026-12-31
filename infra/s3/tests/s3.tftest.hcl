# Roda sem conta AWS: terraform test

mock_provider "aws" {
  mock_data "aws_caller_identity" {
    defaults = { account_id = "123456789012" }
  }
  mock_resource "aws_iam_role" {
    defaults = { arn = "arn:aws:iam::123456789012:role/fluxo-caixa-core-api-s3" }
  }
}

variables {
  origens_cors        = ["https://cashflow.jambu.api.br"]
  papel_github_deploy = "fluxo-caixa-github-deploy"
}

run "bucket_privado_e_nome_dns_valido" {
  assert {
    condition     = aws_s3_bucket.image_profile.bucket == "fluxo-caixa-image-profile-123456789012"
    error_message = "O bucket de fotos de perfil deve usar hífen (image-profile) e sufixo da conta."
  }
  assert {
    condition     = !strcontains(aws_s3_bucket.image_profile.bucket, "_")
    error_message = "O nome do bucket S3 não pode conter underscore (_)."
  }
  assert {
    condition = (
      one(aws_s3_bucket_ownership_controls.image_profile.rule).object_ownership == "BucketOwnerEnforced"
    )
    error_message = "ACLs devem ficar desabilitadas com BucketOwnerEnforced."
  }
}

run "politicas_tls_e_limites_presigned" {
  assert {
    condition = one([
      for s in jsondecode(aws_s3_bucket_policy.image_profile.policy).Statement :
      s.Condition.Bool["aws:SecureTransport"] if s.Sid == "SomenteTls"
    ]) == "false"
    error_message = "O bucket image_profile deve negar requisições sem TLS."
  }
  assert {
    condition = one([
      for s in jsondecode(aws_s3_bucket_policy.image_profile.policy).Statement :
      s.Condition.NumericGreaterThan["s3:signatureAge"] if s.Sid == "UploadPresignAteLimite"
    ]) == "300000"
    error_message = "O bucket image_profile deve recusar assinaturas de upload (PUT) com mais de 5 minutos."
  }
  assert {
    condition = one([
      for s in jsondecode(aws_s3_bucket_policy.image_profile.policy).Statement :
      s.Condition.NumericGreaterThan["s3:signatureAge"] if s.Sid == "LeituraPresignAteLimite"
    ]) == "900000"
    error_message = "O bucket image_profile deve recusar assinaturas de leitura (GET) acima do limite."
  }
}

run "cors_e_lifecycle_image_profile" {
  assert {
    condition = (
      toset(one(aws_s3_bucket_cors_configuration.image_profile.cors_rule).allowed_origins) == toset(["https://cashflow.jambu.api.br"]) &&
      toset(one(aws_s3_bucket_cors_configuration.image_profile.cors_rule).allowed_methods) == toset(["PUT", "GET", "HEAD"])
    )
    error_message = "CORS do bucket image_profile deve aceitar somente as origens HTTPS configuradas e métodos PUT/GET/HEAD."
  }
  assert {
    condition = one([
      for r in aws_s3_bucket_lifecycle_configuration.image_profile.rule :
      one(r.expiration).days if r.id == "apagar-uploads-pendentes" && one(r.filter).prefix == "pendentes/"
    ]) == 1
    error_message = "Uploads não confirmados em pendentes/ devem expirar em 1 dia."
  }
  assert {
    condition = one([
      for r in aws_s3_bucket_lifecycle_configuration.image_profile.rule :
      one(r.abort_incomplete_multipart_upload).days_after_initiation if r.id == "abortar-uploads-incompletos"
    ]) == 1
    error_message = "Uploads multipart incompletos devem ser abortados após 1 dia."
  }
  assert {
    condition     = length(aws_s3_bucket_versioning.image_profile) == 0
    error_message = "Versionamento deve ficar desligado por padrão para garantir purga em até 24h."
  }
}

run "iam_menor_privilegio" {
  assert {
    condition = one([
      for s in jsondecode(aws_iam_role_policy.core_api_s3.policy).Statement :
      s.Resource
    ]) == "${aws_s3_bucket.image_profile.arn}/*"
    error_message = "A role da core-api deve acessar somente objetos do bucket image_profile."
  }
  assert {
    condition = one([
      for s in jsondecode(aws_iam_role_policy.github_passrole_core_api_s3.policy).Statement :
      s.Action
    ]) == "iam:PassRole"
    error_message = "A policy do GitHub deploy deve conceder apenas iam:PassRole na task role da core-api."
  }
}

run "recusa_outra_regiao" {
  command = plan
  variables {
    regiao = "us-east-1"
  }
  expect_failures = [var.regiao]
}

run "recusa_underscore_no_sufixo" {
  command = plan
  variables {
    sufixo_bucket_image_profile = "image_profile"
  }
  expect_failures = [var.sufixo_bucket_image_profile]
}

run "recusa_cors_sem_https" {
  command = plan
  variables {
    origens_cors = ["http://inseguro.local"]
  }
  expect_failures = [var.origens_cors]
}

run "exige_a_role_de_deploy" {
  command = plan
  variables {
    papel_github_deploy = ""
  }
  expect_failures = [var.papel_github_deploy]
}
