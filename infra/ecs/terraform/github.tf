# Acesso do GitHub Actions (.github/workflows/deploy-ecs-*.yml), sem chave fixa.
variable "github_sujeito" {
  description = "Repositório autorizado, no formato imutável do GitHub (gh api repos/DONO/REPO/actions/oidc/customization/sub). Vazio não cria o acesso."
  type        = string
  default     = "repo:Andreson@3244260/fluxo_caixa@1519155093"

  validation {
    condition     = var.github_sujeito == "" || can(regex("^repo:[^*?:]+$", var.github_sujeito))
    error_message = "Informe um único repositório, sem curingas."
  }
}

variable "criar_provedor_github" {
  description = "Mude para false se a conta já tiver o provedor token.actions.githubusercontent.com: só pode haver um."
  type        = bool
  default     = true
}

locals {
  github        = var.github_sujeito == "" ? 0 : 1
  github_oidc   = "token.actions.githubusercontent.com"
  conta         = data.aws_caller_identity.atual.account_id
  servicos_ecs  = "arn:aws:ecs:${var.regiao}:${local.conta}:service/${aws_ecs_cluster.principal.name}/*"
  tarefas_ecs   = "arn:aws:ecs:${var.regiao}:${local.conta}:task-definition/${var.prefixo}-*:*"
  escala_ecs    = "arn:aws:application-autoscaling:${var.regiao}:${local.conta}:scalable-target/*"
  alarmes_ecs   = "arn:aws:cloudwatch:${var.regiao}:${local.conta}:alarm:TargetTracking-service/${aws_ecs_cluster.principal.name}/*"
  roles_tarefas = concat([for r in aws_iam_role.execucao : r.arn], [aws_iam_role.reports_api.arn])
}

resource "aws_iam_openid_connect_provider" "github" {
  count = var.criar_provedor_github ? local.github : 0

  url            = "https://${local.github_oidc}"
  client_id_list = ["sts.amazonaws.com"]
}

resource "aws_iam_role" "github" {
  count = local.github

  name                 = "${var.prefixo}-github-deploy"
  max_session_duration = 7200
  assume_role_policy = jsonencode({
    Version = "2012-10-17"
    Statement = [{
      Effect    = "Allow"
      Action    = "sts:AssumeRoleWithWebIdentity"
      Principal = { Federated = "arn:aws:iam::${local.conta}:oidc-provider/${local.github_oidc}" }
      # Só o ambiente "aws" do repositório: outro fluxo, um fork ou um pull request não entram.
      Condition = { StringEquals = {
        "${local.github_oidc}:aud" = "sts.amazonaws.com"
        "${local.github_oidc}:sub" = "${var.github_sujeito}:environment:aws"
      } }
    }]
  })

  depends_on = [aws_iam_openid_connect_provider.github]
}

# O necessário para ecs.py imagens e deploy. Não lê segredos nem altera rede, bancos ou permissões.
resource "aws_iam_role_policy" "github" {
  count = local.github

  name = "deploy"
  role = aws_iam_role.github[0].id
  policy = jsonencode({
    Version = "2012-10-17"
    Statement = [
      { Effect = "Allow", Action = "ecr:GetAuthorizationToken", Resource = "*" },
      {
        Effect = "Allow"
        Action = [
          "ecr:BatchCheckLayerAvailability", "ecr:BatchGetImage", "ecr:DescribeImages", "ecr:GetDownloadUrlForLayer",
          "ecr:InitiateLayerUpload", "ecr:UploadLayerPart", "ecr:CompleteLayerUpload", "ecr:PutImage",
        ]
        Resource = [for r in aws_ecr_repository.app : r.arn]
      },
      { Effect = "Allow", Action = "ecs:RegisterTaskDefinition", Resource = local.tarefas_ecs },
      { Effect = "Allow", Action = ["ecs:DescribeServices", "ecs:CreateService", "ecs:UpdateService"], Resource = local.servicos_ecs },
      {
        Effect    = "Allow"
        Action    = "iam:PassRole"
        Resource  = local.roles_tarefas
        Condition = { StringEquals = { "iam:PassedToService" = "ecs-tasks.amazonaws.com" } }
      },
      {
        Effect   = "Allow"
        Action   = ["application-autoscaling:RegisterScalableTarget", "application-autoscaling:PutScalingPolicy"]
        Resource = local.escala_ecs
      },
      { Effect = "Allow", Action = "cloudwatch:PutMetricAlarm", Resource = local.alarmes_ecs },
      { Effect = "Allow", Action = "cloudwatch:DescribeAlarms", Resource = "*" },
      # A AWS cria estas roles no primeiro serviço e na primeira escala da conta.
      {
        Effect   = "Allow"
        Action   = "iam:CreateServiceLinkedRole"
        Resource = "arn:aws:iam::${local.conta}:role/aws-service-role/*"
        Condition = { StringEquals = { "iam:AWSServiceName" = [
          "ecs.amazonaws.com", "ecs.application-autoscaling.amazonaws.com",
        ] } }
      },
    ]
  })
}

output "github_role_arn" {
  description = "Segredo AWS_ROLE_ARN do ambiente aws no GitHub."
  value       = one(aws_iam_role.github[*].arn)
}
