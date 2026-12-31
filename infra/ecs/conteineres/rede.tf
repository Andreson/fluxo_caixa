resource "aws_security_group" "servico" {
  for_each = local.servicos

  name        = "${local.nome}-conteiner-${each.key}"
  description = "Tarefa de ${each.key}"
  vpc_id      = local.plataforma.vpc_id
}

resource "aws_vpc_security_group_egress_rule" "servico" {
  for_each = local.servicos

  security_group_id = aws_security_group.servico[each.key].id
  cidr_ipv4         = "0.0.0.0/0"
  ip_protocol       = "-1"
}

locals {
  entradas = merge(
    merge([
      for n, s in local.servicos : {
        for app in s.apps : "${n}-${app}" => { servico = n, porta = s.porta, origem = local.plataforma.security_groups[app] }
      }
    ]...),
    {
      "postgres-keycloak" = { servico = "postgres", porta = 5432, origem = local.keycloak_sg }
      "keycloak-alb"      = { servico = "keycloak", porta = 8443, origem = local.plataforma.alb_security_group }
      "keycloak-saude"    = { servico = "keycloak", porta = 9000, origem = local.plataforma.alb_security_group }
    }
  )
}

resource "aws_vpc_security_group_ingress_rule" "servico" {
  for_each = local.entradas

  security_group_id            = aws_security_group.servico[each.value.servico].id
  referenced_security_group_id = each.value.origem
  ip_protocol                  = "tcp"
  from_port                    = each.value.porta
  to_port                      = each.value.porta
}

# --- Login público: https://<domínio>/auth ---

resource "aws_vpc_security_group_egress_rule" "alb_keycloak" {
  for_each = { https = 8443, saude = 9000 }

  security_group_id            = local.plataforma.alb_security_group
  referenced_security_group_id = local.keycloak_sg
  ip_protocol                  = "tcp"
  from_port                    = each.value
  to_port                      = each.value
}

resource "aws_lb_target_group" "keycloak" {
  name                 = "${local.nome}-keycloak"
  vpc_id               = local.plataforma.vpc_id
  target_type          = "ip"
  port                 = 8443
  protocol             = "HTTPS"
  deregistration_delay = 30

  health_check {
    protocol            = "HTTP"
    port                = 9000
    path                = "/health/ready"
    matcher             = "200"
    interval            = 10
    timeout             = 5
    healthy_threshold   = 2
    unhealthy_threshold = 3
  }
}

# Só o realm do sistema e os arquivos da tela. O console de administração e o realm master ficam fechados.
resource "aws_lb_listener_rule" "keycloak" {
  listener_arn = local.plataforma.alb_listener
  priority     = 5

  action {
    type             = "forward"
    target_group_arn = aws_lb_target_group.keycloak.arn
  }

  condition {
    path_pattern {
      values = ["/auth/realms/fluxo-caixa", "/auth/realms/fluxo-caixa/*", "/auth/resources/*"]
    }
  }
}

# --- Disco dos dados ---

resource "aws_efs_file_system" "dados" {
  creation_token = "${local.nome}-dados"
  encrypted      = true
  tags           = { Name = "${local.nome}-dados" }
}

resource "aws_efs_backup_policy" "dados" {
  file_system_id = aws_efs_file_system.dados.id

  backup_policy {
    status = "ENABLED"
  }
}

resource "aws_security_group" "efs" {
  name        = "${local.nome}-efs"
  description = "Disco dos dados"
  vpc_id      = local.plataforma.vpc_id
}

resource "aws_vpc_security_group_ingress_rule" "efs" {
  for_each = local.com_dados

  security_group_id            = aws_security_group.efs.id
  referenced_security_group_id = aws_security_group.servico[each.key].id
  ip_protocol                  = "tcp"
  from_port                    = 2049
  to_port                      = 2049
}

resource "aws_efs_mount_target" "dados" {
  count = length(local.plataforma.subnets)

  file_system_id  = aws_efs_file_system.dados.id
  subnet_id       = local.plataforma.subnets[count.index]
  security_groups = [aws_security_group.efs.id]
}

# Cada serviço só enxerga a própria pasta.
resource "aws_efs_access_point" "dados" {
  for_each = local.com_dados

  file_system_id = aws_efs_file_system.dados.id

  posix_user {
    uid = each.value.uid
    gid = each.value.gid
  }

  root_directory {
    path = "/${each.key}"

    creation_info {
      owner_uid   = each.value.uid
      owner_gid   = each.value.gid
      permissions = "0700"
    }
  }
}
