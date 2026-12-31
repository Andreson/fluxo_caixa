# Roda sem conta AWS nem cluster: terraform test

mock_provider "aws" {
  mock_data "aws_eks_cluster" {
    defaults = {
      endpoint              = "https://cluster.exemplo"
      certificate_authority = [{ data = "Y2E=" }]
      identity              = [{ oidc = [{ issuer = "https://oidc.exemplo/id/ABC" }] }]
    }
  }
  mock_data "aws_iam_openid_connect_provider" {
    defaults = { arn = "arn:aws:iam::123456789012:oidc-provider/oidc.exemplo/id/ABC" }
  }
  mock_resource "aws_iam_role" {
    defaults = { arn = "arn:aws:iam::123456789012:role/leitor" }
  }
  mock_resource "aws_acm_certificate" {
    defaults = {
      arn = "arn:aws:acm:us-east-2:123456789012:certificate/abc"
      domain_validation_options = [{
        domain_name           = "app.exemplo.com.br"
        resource_record_name  = "_abc.app.exemplo.com.br."
        resource_record_type  = "CNAME"
        resource_record_value = "_def.acm-validations.aws."
      }]
    }
  }
}

mock_provider "helm" {}

variables {
  dominio       = "app.exemplo.com.br"
  jwe_kids      = ["2027-01", "2027-07"]
  jwe_kid_ativo = "2027-07"
}

run "sem_cluster_cria_so_a_parte_da_aws" {
  assert {
    condition     = length(helm_release.certificados) == 0 && length(aws_iam_role.leitor_jwe) == 0
    error_message = "Sem cluster_eks, nada do Kubernetes deveria ser criado."
  }
  assert {
    condition     = output.segredos_jwe["2027-01"] == "fluxo-caixa/jwe/2027-01" && length(output.segredos_jwe) == 2
    error_message = "Cada kid precisa ter o próprio segredo."
  }
  assert {
    condition     = alltrue([for v in aws_secretsmanager_secret_version.jwe : v.secret_string == null || v.secret_string == ""])
    error_message = "A chave privada não pode ficar no state."
  }
  assert {
    condition     = output.certificado_arn == "arn:aws:acm:us-east-2:123456789012:certificate/abc" && output.validacao_dns.tipo == "CNAME"
    error_message = "O certificado e o registro CNAME de validação manual precisam aparecer nas saídas."
  }
}

run "com_cluster_entrega_as_chaves" {
  variables {
    cluster_eks = "teste"
  }
  assert {
    condition = (
      jsondecode(aws_iam_role.leitor_jwe[0].assume_role_policy).Statement[0].Condition.StringEquals["oidc.exemplo/id/ABC:sub"]
      == "system:serviceaccount:fluxo-caixa:leitor-jwe"
    )
    error_message = "Só a service account leitor-jwe pode assumir a role."
  }
  assert {
    condition = (
      yamldecode(helm_release.certificados[0].values[0]).jwe.kidAtivo == "2027-07"
      && length(yamldecode(helm_release.certificados[0].values[0]).jwe.kids) == 2
    )
    error_message = "O chart precisa receber todas as chaves e o kid ativo."
  }
}

run "recusa_kid_ativo_inexistente" {
  command = plan
  variables {
    jwe_kid_ativo = "2030-01"
  }
  expect_failures = [var.jwe_kid_ativo]
}

run "sem_chaves_cria_so_o_certificado" {
  variables {
    jwe_kids      = []
    jwe_kid_ativo = null
  }
  assert {
    condition     = length(output.segredos_jwe) == 0 && output.certificado_arn != ""
    error_message = "Sem jwe_kids, só o certificado deveria existir."
  }
}

run "recusa_jwe_ligado_sem_chaves" {
  command = plan
  variables {
    jwe_kids      = []
    jwe_kid_ativo = null
    jwe_modo      = "required"
  }
  expect_failures = [var.jwe_modo]
}

run "recusa_modo_desconhecido" {
  command = plan
  variables {
    jwe_modo = "ligado"
  }
  expect_failures = [var.jwe_modo]
}

run "recusa_outra_regiao" {
  command = plan
  variables {
    regiao = "us-east-1"
  }
  expect_failures = [var.regiao]
}
