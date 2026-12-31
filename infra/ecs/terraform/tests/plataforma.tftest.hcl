# Roda sem conta AWS: terraform test

mock_provider "aws" {
  mock_data "aws_availability_zones" {
    defaults = { names = ["us-east-2a", "us-east-2b", "us-east-2c"] }
  }
  mock_data "aws_caller_identity" {
    defaults = { account_id = "123456789012" }
  }
  mock_resource "aws_lb" {
    defaults = {
      arn      = "arn:aws:elasticloadbalancing:us-east-2:123456789012:loadbalancer/app/x/1"
      dns_name = "fluxo-caixa-123.us-east-2.elb.amazonaws.com"
    }
  }
  mock_resource "aws_lb_listener" {
    defaults = { arn = "arn:aws:elasticloadbalancing:us-east-2:123456789012:listener/app/x/1/2" }
  }
  mock_resource "aws_lb_target_group" {
    defaults = { arn = "arn:aws:elasticloadbalancing:us-east-2:123456789012:targetgroup/x/1" }
  }
  mock_resource "aws_wafv2_web_acl" {
    defaults = { arn = "arn:aws:wafv2:us-east-2:123456789012:regional/webacl/x/1" }
  }
}

variables {
  dominio         = "app.exemplo.com.br"
  certificado_arn = "arn:aws:acm:us-east-2:123456789012:certificate/abc"
}

run "so_frontend_e_apis_sao_expostos" {
  assert {
    condition     = toset(keys(aws_lb_target_group.app)) == toset(["core-api", "reports-api", "frontend"])
    error_message = "Só o frontend e as duas APIs podem receber tráfego do ALB."
  }
  assert {
    condition = toset(keys(aws_vpc_security_group_ingress_rule.app)) == toset([
      "core-api-8443", "core-api-9081", "reports-api-8444", "reports-api-9084", "frontend-8443"
    ])
    error_message = "Os workers não podem ter entrada."
  }
  assert {
    condition     = alltrue([for t in aws_lb_target_group.app : t.protocol == "HTTPS"])
    error_message = "O TLS precisa ir até o serviço (D15)."
  }
}

run "cada_app_le_so_o_proprio_segredo" {
  assert {
    condition = alltrue([
      for nome, p in aws_iam_role_policy.execucao :
      one([for s in jsondecode(p.policy).Statement : s.Resource if s.Action == "secretsmanager:GetSecretValue"])
      == aws_secretsmanager_secret.app[nome].arn
    ])
    error_message = "A role de execução só pode ler o segredo da própria aplicação."
  }
  assert {
    condition     = [for nome, a in output.deploy.apps : nome if a.TASK_ROLE_ARN != null] == ["reports-api"]
    error_message = "Só a reports-api usa a AWS pelo código."
  }
}

run "link_do_pdf_vale_ate_15_minutos" {
  assert {
    condition = one([
      for s in jsondecode(aws_s3_bucket_policy.exportacoes.policy).Statement :
      s.Condition.NumericGreaterThan["s3:signatureAge"] if s.Sid == "LinkDeAte15Minutos"
    ]) == "900000"
    error_message = "O bucket precisa recusar assinaturas com mais de 15 minutos."
  }
}

run "um_nat_atende_as_duas_zonas" {
  variables {
    nat_por_zona = false
  }
  assert {
    condition     = length(aws_nat_gateway.principal) == 1 && length(aws_route_table.privada) == 2
    error_message = "Com nat_por_zona = false deve haver um NAT só."
  }
}

run "recusa_prefixo_longo" {
  command = plan
  variables {
    prefixo = "um-prefixo-comprido-demais"
  }
  expect_failures = [var.prefixo]
}

run "recusa_outra_regiao" {
  command = plan
  variables {
    regiao = "us-east-1"
  }
  expect_failures = [var.regiao]
}

run "recusa_certificado_de_outra_regiao" {
  command = plan
  variables {
    certificado_arn = "arn:aws:acm:us-east-1:123456789012:certificate/abc"
  }
  expect_failures = [var.certificado_arn]
}
