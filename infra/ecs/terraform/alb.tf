resource "aws_lb" "principal" {
  name                       = var.prefixo
  load_balancer_type         = "application"
  security_groups            = [aws_security_group.alb.id]
  subnets                    = [for s in aws_subnet.publica : s.id]
  idle_timeout               = 120
  drop_invalid_header_fields = true
  enable_deletion_protection = var.protecao_exclusao
  # Sem access_logs de propósito: eles guardariam a URL com filtros de relatório e o código de login.
}

# TLS até o serviço (research D15). O ALB não valida o certificado do destino.
resource "aws_lb_target_group" "app" {
  for_each = local.expostas

  name                 = "${var.prefixo}-${each.key}"
  vpc_id               = aws_vpc.principal.id
  target_type          = "ip"
  port                 = each.value.entrada.porta
  protocol             = "HTTPS"
  deregistration_delay = 30

  health_check {
    protocol            = each.value.saude.protocolo
    port                = each.value.saude.porta
    path                = each.value.saude.caminho
    matcher             = "200"
    interval            = 10
    timeout             = 5
    healthy_threshold   = 2
    unhealthy_threshold = 3
  }
}

resource "aws_lb_listener" "https" {
  load_balancer_arn = aws_lb.principal.arn
  port              = 443
  protocol          = "HTTPS"
  ssl_policy        = "ELBSecurityPolicy-TLS13-1-2-2021-06"
  certificate_arn   = var.certificado_arn

  default_action {
    type             = "forward"
    target_group_arn = aws_lb_target_group.app["frontend"].arn
  }
}

resource "aws_lb_listener_rule" "api" {
  for_each = { for nome, app in local.expostas : nome => app if app.entrada.rotas != null }

  listener_arn = aws_lb_listener.https.arn
  priority     = each.value.entrada.prioridade

  action {
    type             = "forward"
    target_group_arn = aws_lb_target_group.app[each.key].arn
  }

  condition {
    path_pattern {
      values = each.value.entrada.rotas
    }
  }
}

resource "aws_lb_listener" "http" {
  load_balancer_arn = aws_lb.principal.arn
  port              = 80
  protocol          = "HTTP"

  default_action {
    type = "redirect"

    redirect {
      port        = "443"
      protocol    = "HTTPS"
      status_code = "HTTP_301"
    }
  }
}

resource "aws_wafv2_web_acl" "principal" {
  name  = var.prefixo
  scope = "REGIONAL"

  default_action {
    allow {}
  }

  rule {
    name     = "limite-por-endereco"
    priority = 1

    action {
      block {
        custom_response {
          response_code = 429
        }
      }
    }

    statement {
      rate_based_statement {
        limit              = var.limite_requisicoes
        aggregate_key_type = "IP"
      }
    }

    visibility_config {
      cloudwatch_metrics_enabled = true
      metric_name                = "limite-por-endereco"
      sampled_requests_enabled   = false
    }
  }

  visibility_config {
    cloudwatch_metrics_enabled = true
    metric_name                = var.prefixo
    sampled_requests_enabled   = false
  }
}

resource "aws_wafv2_web_acl_association" "alb" {
  resource_arn = aws_lb.principal.arn
  web_acl_arn  = aws_wafv2_web_acl.principal.arn
}

data "aws_route53_zone" "publica" {
  name         = var.zona_route53
  private_zone = false
}

resource "aws_route53_record" "sistema" {
  zone_id = data.aws_route53_zone.publica.zone_id
  name    = var.dominio
  type    = "A"

  alias {
    name                   = aws_lb.principal.dns_name
    zone_id                = aws_lb.principal.zone_id
    evaluate_target_health = false
  }
}
