# O provedor OIDC do GitHub é criado por infra/ecs/terraform/github.tf.
resource "aws_iam_role" "terraform" {
  name                 = local.role
  max_session_duration = 7200
  assume_role_policy = jsonencode({
    Version = "2012-10-17"
    Statement = [{
      Effect    = "Allow"
      Action    = "sts:AssumeRoleWithWebIdentity"
      Principal = { Federated = local.provedor }
      # Só o ambiente "aws-infra" do repositório: outro fluxo, um fork ou um pull request não entram.
      Condition = { StringEquals = {
        "${local.github_oidc}:aud" = "sts.amazonaws.com"
        "${local.github_oidc}:sub" = "${var.github_sujeito}:environment:aws-infra"
      } }
    }]
  })
}

# Esta role cria outras roles, então quem a usa pode ampliar o próprio acesso. A proteção é o ambiente "aws-infra":
# só a main, e com aprovação.
resource "aws_iam_role_policy" "terraform" {
  name = "administrar-infraestrutura"
  role = aws_iam_role.terraform.id
  policy = jsonencode({
    Version = "2012-10-17"
    Statement = [
      {
        Sid    = "ServicosNaRegiao"
        Effect = "Allow"
        Action = [
          "acm:*", "apigateway:*", "cloudwatch:*", "cognito-idp:*", "ec2:*", "elasticache:*", "elasticfilesystem:*",
          "elasticloadbalancing:*", "lambda:*", "logs:*", "mq:*", "rds:*", "servicediscovery:*", "wafv2:*",
          "eks:DescribeCluster", "kms:CreateGrant", "kms:Decrypt", "kms:DescribeKey", "kms:GenerateDataKey*",
          "secretsmanager:ListSecrets", "ssm:DescribeParameters",
        ]
        Resource  = "*"
        Condition = { StringEquals = { "aws:RequestedRegion" = var.regiao } }
      },
      # Sem tarefas, serviços nem envio de imagens: isso é do deploy.
      {
        Sid    = "ClusterERepositorios"
        Effect = "Allow"
        Action = [
          "ecs:CreateCluster", "ecs:DeleteCluster", "ecs:UpdateCluster", "ecs:UpdateClusterSettings",
          "ecs:PutClusterCapacityProviders", "ecs:Describe*", "ecs:List*", "ecs:TagResource", "ecs:UntagResource",
          "ecr:CreateRepository", "ecr:DeleteRepository", "ecr:Describe*", "ecr:List*", "ecr:GetLifecyclePolicy",
          "ecr:GetRepositoryPolicy", "ecr:PutLifecyclePolicy", "ecr:DeleteLifecyclePolicy",
          "ecr:PutImageScanningConfiguration", "ecr:PutImageTagMutability", "ecr:TagResource", "ecr:UntagResource",
        ]
        Resource  = "*"
        Condition = { StringEquals = { "aws:RequestedRegion" = var.regiao } }
      },
      {
        Sid    = "SoComOPrefixo"
        Effect = "Allow"
        Action = ["secretsmanager:*", "sns:*", "ssm:*"]
        Resource = [
          "arn:aws:secretsmanager:${var.regiao}:${local.conta}:secret:${var.prefixo}/*",
          "arn:aws:sns:${var.regiao}:${local.conta}:${var.prefixo}-*",
          "arn:aws:ssm:${var.regiao}:${local.conta}:parameter/${var.prefixo}/*",
        ]
      },
      { Sid = "Buckets", Effect = "Allow", Action = "s3:*", Resource = ["arn:aws:s3:::${var.prefixo}-*"] },
      # O Cloud Map cria zonas privadas no Route 53, que é um serviço global.
      {
        Sid    = "ZonasPrivadas"
        Effect = "Allow"
        Action = [
          "route53:CreateHostedZone", "route53:DeleteHostedZone", "route53:GetHostedZone",
          "route53:GetChange", "route53:ListHostedZones", "route53:ListHostedZonesByName",
          "route53:ListHostedZonesByVPC", "route53:AssociateVPCWithHostedZone",
          "route53:DisassociateVPCFromHostedZone", "route53:ChangeResourceRecordSets",
          "route53:ListResourceRecordSets", "route53:ListTagsForResource",
        ]
        Resource = "*"
      },
      {
        Sid    = "Roles"
        Effect = "Allow"
        Action = [
          "iam:CreateRole", "iam:DeleteRole", "iam:GetRole", "iam:UpdateRole", "iam:UpdateAssumeRolePolicy", "iam:PassRole",
          "iam:TagRole", "iam:UntagRole", "iam:PutRolePolicy", "iam:GetRolePolicy", "iam:DeleteRolePolicy",
          "iam:ListRolePolicies", "iam:ListAttachedRolePolicies", "iam:ListInstanceProfilesForRole",
        ]
        Resource = "arn:aws:iam::${local.conta}:role/${var.prefixo}-*"
      },
      {
        Sid    = "ProvedorDoGithub"
        Effect = "Allow"
        Action = [
          "iam:CreateOpenIDConnectProvider", "iam:DeleteOpenIDConnectProvider", "iam:GetOpenIDConnectProvider",
          "iam:TagOpenIDConnectProvider", "iam:UntagOpenIDConnectProvider", "iam:UpdateOpenIDConnectProviderThumbprint",
          "iam:AddClientIDToOpenIDConnectProvider", "iam:RemoveClientIDFromOpenIDConnectProvider",
        ]
        Resource = local.provedor
      },
      {
        Sid      = "RolesDosServicosDaAws"
        Effect   = "Allow"
        Action   = "iam:CreateServiceLinkedRole"
        Resource = "arn:aws:iam::${local.conta}:role/aws-service-role/*"
      },
      # A própria role e o histórico do state só mudam pela mão de um administrador.
      {
        Sid    = "NaoAlteraASiMesma"
        Effect = "Deny"
        Action = [
          "iam:DeleteRole", "iam:UpdateRole", "iam:UpdateAssumeRolePolicy", "iam:PutRolePolicy", "iam:DeleteRolePolicy",
          "iam:PassRole",
        ]
        Resource = local.role_arn
      },
      {
        Sid    = "PreservaOState"
        Effect = "Deny"
        Action = [
          "s3:DeleteBucket", "s3:DeleteBucketPolicy", "s3:PutBucketPolicy", "s3:PutBucketVersioning",
          "s3:PutBucketPublicAccessBlock", "s3:PutEncryptionConfiguration", "s3:PutLifecycleConfiguration",
          "s3:DeleteObjectVersion",
        ]
        Resource = [local.bucket_arn, "${local.bucket_arn}/*"]
      },
    ]
  })
}
