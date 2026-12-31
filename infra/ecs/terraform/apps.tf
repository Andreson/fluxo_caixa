# As cinco aplicações. Só as que têm "entrada" recebem tráfego do ALB; os workers não recebem nenhum.
locals {
  apps = {
    core-api = {
      entrada = { porta = 8443, rotas = ["/api/core", "/api/core/*"], prioridade = 10 }
      saude   = { porta = 9081, protocolo = "HTTP", caminho = "/actuator/health/readiness" }
    }
    reports-api = {
      entrada = { porta = 8444, rotas = ["/api/reports", "/api/reports/*"], prioridade = 20 }
      saude   = { porta = 9084, protocolo = "HTTP", caminho = "/actuator/health/readiness" }
    }
    frontend = {
      entrada = { porta = 8443, rotas = null, prioridade = null } # destino padrão do ALB
      saude   = { porta = 8443, protocolo = "HTTPS", caminho = "/" }
    }
    producer-outbox-relay       = { entrada = null, saude = null }
    consumer-consolidation-data = { entrada = null, saude = null }
  }

  expostas = { for nome, app in local.apps : nome => app if app.entrada != null }

  # Portas que o ALB alcança em cada aplicação: a de entrada e a de saúde.
  portas_alb = merge([
    for nome, app in local.expostas : {
      for porta in distinct([app.entrada.porta, app.saude.porta]) : "${nome}-${porta}" => { app = nome, porta = porta }
    }
  ]...)
}
