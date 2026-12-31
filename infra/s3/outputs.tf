output "bucket_image_profile_nome" {
  description = "Nome do bucket S3 de fotos de perfil (core-api)."
  value       = aws_s3_bucket.image_profile.bucket
}

output "bucket_image_profile_arn" {
  description = "ARN do bucket S3 de fotos de perfil."
  value       = aws_s3_bucket.image_profile.arn
}

output "bucket_image_profile_dominio_regional" {
  description = "Endpoint regional do bucket image_profile em us-east-2."
  value       = aws_s3_bucket.image_profile.bucket_regional_domain_name
}

output "core_api_task_role_arn" {
  description = "ARN da ECS Task Role da core-api com acesso exclusivo ao bucket image_profile."
  value       = aws_iam_role.core_api_s3.arn
}

output "eks_core_api_role_arn" {
  description = "ARN da role IRSA da core-api no EKS (quando cluster_eks é informado)."
  value       = one(aws_iam_role.eks_core_api_s3[*].arn)
}

output "integracao_ecs" {
  description = "Valores que a definição de tarefa da core-api vai precisar na spec 004."
  value = {
    AWS_REGION              = var.regiao
    S3_IMAGE_PROFILE_BUCKET = aws_s3_bucket.image_profile.bucket
    CORE_API_TASK_ROLE_ARN  = aws_iam_role.core_api_s3.arn
  }
}
