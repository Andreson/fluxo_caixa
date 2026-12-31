# Acesso do GitHub Actions. Roda sem conta AWS: terraform test

mock_provider "aws" {
  mock_data "aws_availability_zones" {
    defaults = { names = ["sa-east-1a", "sa-east-1b", "sa-east-1c"] }
  }
  mock_data "aws_caller_identity" {
    defaults = { account_id = "123456789012" }
  }
  mock_resource "aws_lb" {
    defaults = { arn = "arn:aws:elasticloadbalancing:sa-east-1:123456789012:loadbalancer/app/x/1" }
  }
  mock_resource "aws_lb_listener" {
    defaults = { arn = "arn:aws:elasticloadbalancing:sa-east-1:123456789012:listener/app/x/1/2" }
  }
  mock_resource "aws_lb_target_group" {
    defaults = { arn = "arn:aws:elasticloadbalancing:sa-east-1:123456789012:targetgroup/x/1" }
  }
  mock_resource "aws_wafv2_web_acl" {
    defaults = { arn = "arn:aws:wafv2:sa-east-1:123456789012:regional/webacl/x/1" }
  }
}

variables {
  zona_route53    = "exemplo.com.br"
  dominio         = "app.exemplo.com.br"
  certificado_arn = "arn:aws:acm:sa-east-1:123456789012:certificate/abc"
}

run "so_o_ambiente_aws_do_repositorio_entra" {
  assert {
    condition = jsondecode(aws_iam_role.github[0].assume_role_policy).Statement[0].Condition == {
      StringEquals = {
        "token.actions.githubusercontent.com:aud" = "sts.amazonaws.com"
        "token.actions.githubusercontent.com:sub" = "repo:Andreson@3244260/fluxo_caixa@1519155093:environment:aws"
      }
    }
    error_message = "A role deve aceitar só o ambiente aws do repositório."
  }
}

run "deploy_nao_le_segredos_nem_tem_permissao_geral" {
  assert {
    condition = alltrue([
      for s in jsondecode(aws_iam_role_policy.github[0].policy).Statement : alltrue([
        for a in flatten([s.Action]) : !startswith(a, "secretsmanager:") && !strcontains(a, "*")
      ])
    ])
    error_message = "O deploy não pode ler segredos nem usar curinga nas ações."
  }
  assert {
    condition = toset([
      for s in jsondecode(aws_iam_role_policy.github[0].policy).Statement : s.Action if try(s.Resource == "*", false)
    ]) == toset(["ecr:GetAuthorizationToken", "cloudwatch:DescribeAlarms"])
    error_message = "Só as ações que a AWS não permite restringir podem valer para todos os recursos."
  }
}

run "sem_repositorio_nao_ha_acesso" {
  variables {
    github_sujeito = ""
  }
  assert {
    condition     = length(aws_iam_role.github) == 0 && length(aws_iam_openid_connect_provider.github) == 0
    error_message = "Sem repositório, nada do GitHub deve ser criado."
  }
}

run "recusa_curinga" {
  command = plan
  variables {
    github_sujeito = "repo:Andreson@3244260/*"
  }
  expect_failures = [var.github_sujeito]
}
