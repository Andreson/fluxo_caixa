locals {
  plataforma = jsondecode(file("${path.module}/${var.plataforma_arquivo}"))
  nome       = local.plataforma.prefixo

  # Quem acessa cada serviço. A separação entre escrita e leitura vale também na rede.
  acessos = {
    postgres   = { porta = 5432, apps = ["core-api", "producer-outbox-relay"] }
    documentdb = { porta = 27017, apps = ["consumer-consolidation-data", "reports-api"] }
    rabbitmq   = { porta = 5671, apps = ["producer-outbox-relay", "consumer-consolidation-data"] }
    redis      = { porta = 6379, apps = ["reports-api"] }
  }

  entradas = merge(
    merge([
      for servico, a in local.acessos : {
        for app in a.apps : "${servico}-${app}" => {
          servico = servico, porta = a.porta, origem = local.plataforma.security_groups[app]
        }
      }
    ]...),
    {
      # O RabbitMQ é preparado pela API de gestão, na porta 443.
      for servico, porta in { postgres = 5432, documentdb = 27017, rabbitmq = 443 } :
      "${servico}-preparo" => { servico = servico, porta = porta, origem = aws_security_group.preparo.id }
    }
  )
}

resource "aws_security_group" "servico" {
  for_each = local.acessos

  name        = "${local.nome}-dados-${each.key}"
  description = "Acesso a ${each.key}"
  vpc_id      = local.plataforma.vpc_id
}

resource "aws_vpc_security_group_ingress_rule" "servico" {
  for_each = local.entradas

  security_group_id            = aws_security_group.servico[each.value.servico].id
  referenced_security_group_id = each.value.origem
  ip_protocol                  = "tcp"
  from_port                    = each.value.porta
  to_port                      = each.value.porta
}

resource "aws_security_group" "preparo" {
  name        = "${local.nome}-dados-preparo"
  description = "Tarefa que cria usuarios, permissoes e filas"
  vpc_id      = local.plataforma.vpc_id
}

resource "aws_vpc_security_group_egress_rule" "preparo" {
  security_group_id = aws_security_group.preparo.id
  cidr_ipv4         = "0.0.0.0/0"
  ip_protocol       = "-1"
}
