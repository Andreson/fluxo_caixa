# Roda sem conta AWS: terraform test

mock_provider "aws" {
  mock_data "aws_caller_identity" {
    defaults = { account_id = "123456789012" }
  }
  mock_resource "aws_iam_role" {
    defaults = { arn = "arn:aws:iam::123456789012:role/x" }
  }
  mock_resource "aws_lb_target_group" {
    defaults = { arn = "arn:aws:elasticloadbalancing:us-east-2:123456789012:targetgroup/x/1" }
  }
}

variables {
  plataforma_arquivo = "tests/plataforma.json"
}

run "cada_app_so_alcanca_os_proprios_servicos" {
  assert {
    condition = toset(keys(aws_vpc_security_group_ingress_rule.servico)) == toset([
      "postgres-core-api", "postgres-producer-outbox-relay", "postgres-keycloak",
      "mongo-consumer-consolidation-data", "mongo-reports-api",
      "rabbitmq-producer-outbox-relay", "rabbitmq-consumer-consolidation-data",
      "redis-reports-api", "keycloak-core-api", "keycloak-alb", "keycloak-saude",
    ])
    error_message = "A separação entre escrita e leitura precisa valer na rede."
  }
  assert {
    condition     = alltrue([for r in aws_vpc_security_group_ingress_rule.servico : r.cidr_ipv4 == null])
    error_message = "A entrada só pode vir de grupos de segurança, nunca de endereços."
  }
}

run "dados_criptografados_e_separados" {
  assert {
    condition = (aws_efs_file_system.dados.encrypted && aws_efs_backup_policy.dados.backup_policy[0].status == "ENABLED"
    && toset(keys(aws_efs_access_point.dados)) == toset(["postgres", "mongo", "rabbitmq"]))
    error_message = "Os dados precisam de criptografia, cópia diária e uma pasta por serviço."
  }
}

run "console_do_keycloak_nao_e_publico" {
  assert {
    condition = alltrue(flatten([
      for c in aws_lb_listener_rule.keycloak.condition : [
        for p in c.path_pattern : [
          for v in p.values : startswith(v, "/auth/realms/fluxo-caixa") || v == "/auth/resources/*"
        ]
      ]
    ]))
    error_message = "Só o realm do sistema pode ser alcançado pela internet."
  }
}

run "github_nao_le_segredos" {
  assert {
    condition = alltrue(flatten([
      for s in jsondecode(aws_iam_role_policy.github[0].policy).Statement : [
        for a in s.Action : !startswith(a, "secretsmanager:") && !strcontains(a, "*")
      ]
    ]))
    error_message = "O deploy não pode ler segredos nem usar curinga nas ações."
  }
}
