resource "helm_release" "cert_manager" {
  count = local.no_cluster && var.instalar_cert_manager ? 1 : 0

  name             = "cert-manager"
  namespace        = "cert-manager"
  create_namespace = true
  repository       = "https://charts.jetstack.io"
  chart            = "cert-manager"
  version          = "v1.22.0"

  values = [yamlencode({ crds = { enabled = true } })]
}

resource "helm_release" "external_secrets" {
  count = local.no_cluster && var.instalar_external_secrets ? 1 : 0

  name             = "external-secrets"
  namespace        = "external-secrets"
  create_namespace = true
  repository       = "https://charts.external-secrets.io"
  chart            = "external-secrets"
  version          = "3.0.0"
}

# CA interna, certificados dos serviços e entrega das chaves JWE. É um chart local porque os CRDs
# acima ainda não existem no primeiro plan, o que impede o uso de kubernetes_manifest.
resource "helm_release" "certificados" {
  count = local.no_cluster ? 1 : 0

  name             = "certificados"
  namespace        = var.namespace
  create_namespace = true
  chart            = "${path.module}/charts/certificados"

  values = [yamlencode({
    prefixo     = var.prefixo
    regiao      = var.regiao
    servicosTls = var.servicos_tls
    jwe = {
      modo           = var.jwe_modo
      kidAtivo       = var.jwe_kid_ativo
      kids           = var.jwe_kids
      serviceAccount = local.service_account
      roleArn        = aws_iam_role.leitor_jwe[0].arn
    }
  })]

  depends_on = [
    helm_release.cert_manager,
    helm_release.external_secrets,
    aws_iam_role_policy.leitor_jwe,
    aws_secretsmanager_secret_version.jwe,
  ]
}
