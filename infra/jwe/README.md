# Certificados e chaves JWE em produção

Terraform que prepara o TLS e as chaves do JWE (research D13 a D15) na AWS. O ambiente local não usa esta pasta: lá os certificados vêm de `infra/scripts/gerar-certificados.sh`.

| Arquivo | O que cria |
| :--- | :--- |
| `acm.tf` | Certificado público do ALB, validado por DNS e renovado pelo ACM |
| `jwe.tf` | Uma chave RSA 3072 por `kid`, no Secrets Manager |
| `iam.tf` | Permissão de leitura das chaves, só para a service account `leitor-jwe` |
| `kubernetes.tf` | cert-manager, External Secrets e o chart `charts/certificados` (CA interna, certificados dos serviços e Secret das chaves) |

JWE usa um par de chaves, não um certificado. A chave privada é gerada como recurso efêmero e gravada por argumento write-only: **não aparece no state nem no plan**.

## Pré-requisitos

- Terraform 1.11 ou superior e AWS CLI autenticado.
- Para a parte do cluster: EKS existente, com provedor OIDC cadastrado no IAM e AWS Load Balancer Controller.
- Se o cluster já tiver cert-manager ou External Secrets, use `instalar_cert_manager = false` ou `instalar_external_secrets = false`. A CA interna supõe o cert-manager no namespace `cert-manager`.

## Uso

```bash
cd infra/jwe
cp terraform.tfvars.example terraform.tfvars   # preencha; fica fora do Git
terraform init
terraform plan -out jwe.tfplan
terraform apply jwe.tfplan
```

Após o `apply`, rode `terraform output validacao_dns`, crie esse registro `CNAME` manualmente no seu provedor DNS (mantenha-o permanentemente para renovação automática) e aguarde o certificado ficar com status `ISSUED` no ACM antes de aplicar `infra/ecs/terraform`.

**Só o certificado,** sem as chaves JWE, que são do segundo MVP:

```bash
terraform apply -target=aws_acm_certificate.publico
terraform output validacao_dns     # CNAME a criar no provedor DNS
```

O certificado é sempre emitido em `us-east-2` (Ohio), a região do ALB, mesmo que `AWS_REGION` aponte para outra. Um certificado de outra região não pode ser movido nem usado: emita um novo e apague o antigo.

Para acompanhar: `aws acm describe-certificate --region us-east-2 --certificate-arn "$(terraform output -raw certificado_arn)" --query Certificate.Status`.

Sem `cluster_eks`, só a parte da AWS é criada. Informe-o depois e aplique de novo para configurar o cluster. Antes do uso real, configure o backend S3 em `versions.tf`.

## Ligação com os serviços

| Recurso no cluster | Uso |
| :--- | :--- |
| Secret `core-api-tls`, `reports-api-tls`, `frontend-tls` | Montar em `/etc/tls`; nas APIs, `TLS_CERTIFICADO=file:/etc/tls/tls.crt` e `TLS_CHAVE=file:/etc/tls/tls.key` |
| Secret `core-api-jwe` | Um arquivo `<kid>.pem` (PKCS#8) por chave; montar **somente** na `core-api` |
| ConfigMap `core-api-jwe` | `JWE_MODO` e `JWE_KID_ATIVO` |
| `terraform output anotacoes_ingress` | Anotações do Ingress |

Os manifestos que consomem esses recursos são as tarefas T113 e T114. A leitura das chaves pela `core-api` é a T126: até lá, mantenha `jwe_modo = "disabled"`.

## Rotação da chave JWE

1. Acrescente o novo `kid` em `jwe_kids`, sem mudar `jwe_kid_ativo`, e aplique.
2. Espere a chave chegar a todas as réplicas (sincronização de até 1 h, mais reinício da `core-api` se ela não recarregar arquivos).
3. Mude `jwe_kid_ativo`, aplique e reinicie a `core-api`, porque o ConfigMap é lido na partida.
4. Após alguns dias, retire o `kid` antigo e aplique. O segredo ainda pode ser recuperado por 30 dias.

Em caso de vazamento, faça os passos 1 a 4 sem o período de espera do passo 4. Não altere `secret_string_wo_version`: isso trocaria a chave mantendo o mesmo `kid`.

## Testes

```bash
terraform test   # usa providers simulados: não precisa de conta AWS nem de cluster
```
