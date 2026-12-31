mock_provider "aws" {
  mock_data "aws_caller_identity" {
    defaults = { account_id = "123456789012" }
  }
  mock_resource "aws_iam_role" {
    defaults = { arn = "arn:aws:iam::123456789012:role/fluxo-caixa-terraform" }
  }
}

run "so_o_ambiente_aws_infra_do_repositorio" {
  assert {
    condition = (
      jsondecode(aws_iam_role.terraform.assume_role_policy).Statement[0].Condition.StringEquals["token.actions.githubusercontent.com:sub"]
      == "repo:Andreson@3244260/fluxo_caixa@1519155093:environment:aws-infra"
    )
    error_message = "Só o ambiente aws-infra deste repositório pode assumir a role."
  }
}

run "nao_implanta_conteineres_nem_altera_a_si_mesma" {
  assert {
    condition = alltrue([
      for s in jsondecode(aws_iam_role_policy.terraform.policy).Statement : s.Effect == "Deny" ? true :
      !anytrue([for a in flatten([s.Action]) : contains(["*", "iam:*", "ecs:*", "ecr:*", "ecs:RunTask", "ecs:CreateService", "ecs:UpdateService", "ecs:RegisterTaskDefinition", "ecr:PutImage"], a)])
    ])
    error_message = "Tarefas, serviços e imagens são do deploy; o acesso ao IAM é só por ações nomeadas."
  }
  assert {
    condition = anytrue([
      for s in jsondecode(aws_iam_role_policy.terraform.policy).Statement :
      s.Effect == "Deny" && s.Resource == "arn:aws:iam::123456789012:role/fluxo-caixa-terraform" && contains(s.Action, "iam:PutRolePolicy")
    ])
    error_message = "A role não pode ampliar as próprias permissões diretamente."
  }
}

run "state_versionado_criptografado_e_privado" {
  assert {
    condition = (
      aws_s3_bucket_versioning.state.versioning_configuration[0].status == "Enabled"
      && one(aws_s3_bucket_server_side_encryption_configuration.state.rule).apply_server_side_encryption_by_default[0].sse_algorithm == "AES256"
      && aws_s3_bucket_public_access_block.state.restrict_public_buckets
      && aws_s3_bucket_public_access_block.state.block_public_policy
      && strcontains(aws_s3_bucket_policy.state.policy, "aws:SecureTransport")
    )
    error_message = "O state guarda dados sensíveis: precisa de versões, criptografia, TLS e bloqueio público."
  }
}

run "recusa_curinga_no_repositorio" {
  command = plan
  variables { github_sujeito = "repo:*" }
  expect_failures = [var.github_sujeito]
}

run "recusa_outra_regiao" {
  command = plan
  variables { regiao = "outra" }
  expect_failures = [var.regiao]
}
