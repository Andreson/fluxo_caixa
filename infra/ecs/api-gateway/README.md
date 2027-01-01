# AWS API Gateway para as APIs Java no ECS

> **Ainda não foi criado na AWS.** Hoje o acesso é direto pelo ALB.
>
> **Falta uma rota:** `POST /api/reports/v1/reports/export/{jobId}/download-link`, do link do PDF, não está em `rotas.tf`. Inclua-a antes de aplicar, ou a exportação em PDF não funcionará pelo gateway.

Terraform para provisionar um **API Gateway v2 (HTTP API)** na região `us-east-2`, conectado de forma privada aos contêineres ECS Fargate (`core-api` e `reports-api`) via **VPC Link** → **listener HTTPS do ALB** (com verificação TLS SNI do domínio da plataforma).

| Arquivo | Conteúdo |
| :--- | :--- |
| `vpc_link.tf` | Security group do VPC Link, liberação na porta `443` do ALB e `aws_apigatewayv2_vpc_link` nas subnets privadas |
| `rotas.tf` | Catálogo explícito dos 19 endpoints de negócio (14 `core-api` + 5 `reports-api`) e 6 rotas opcionais de Swagger |
| `apigateway.tf` | HTTP API, integrações `HTTP_PROXY`, authorizer JWT opcional, logs de acesso sem query string/corpo e domínio customizado opcional |
| `outputs.tf` | `api_id`, `api_endpoint`, `vpc_link_id`, `rotas_configuradas` e `custom_domain_target` |

## Endpoints roteados

### `core-api` (`/api/core` → ECS porta `8443`)

| Método | Rota no API Gateway | Perfil | Observação |
| :--- | :--- | :--- | :--- |
| `GET` | `/api/core/v1/categories` | `OPERADOR`, `GERENTE` | Lista categorias |
| `POST` | `/api/core/v1/categories` | `OPERADOR`, `GERENTE` | Cria categoria |
| `POST` | `/api/core/v1/categories/{id}/deactivate` | `OPERADOR`, `GERENTE` | Inativa categoria |
| `GET` | `/api/core/v1/payment-methods` | `OPERADOR`, `GERENTE` | Lista meios de pagamento |
| `POST` | `/api/core/v1/transactions` | `OPERADOR`, `GERENTE` | Registra lançamento (`Idempotency-Key`) |
| `GET` | `/api/core/v1/transactions` | `OPERADOR`, `GERENTE` | Lançamentos recentes (7 dias) |
| `POST` | `/api/core/v1/transactions/{id}/reverse` | `GERENTE` | Estorno total (`Idempotency-Key`) |
| `GET` | `/api/core/v1/users` | `GERENTE` | Lista usuários da empresa |
| `POST` | `/api/core/v1/users` | `GERENTE` | Cadastra usuário |
| `POST` | `/api/core/v1/users/{userId}/disable` | `GERENTE` | Desabilita usuário |
| `POST` | `/api/core/v1/users/{userId}/enable` | `GERENTE` | Reabilita usuário |
| `POST` | `/api/core/v1/users/{userId}/temporary-password` | `GERENTE` | Gera nova senha provisória |
| `GET` | `/api/core/v1/me/password-notice` | `OPERADOR`, `GERENTE` | Consulta aviso de senha redefinida |
| `DELETE` | `/api/core/v1/me/password-notice` | `OPERADOR`, `GERENTE` | Confirma leitura do aviso |

### `reports-api` (`/api/reports` → ECS porta `8444`)

| Método | Rota no API Gateway | Perfil | Observação |
| :--- | :--- | :--- | :--- |
| `GET` | `/api/reports/v1/reports/daily-balance` | `GERENTE` | Saldo diário ou totais filtrados |
| `GET` | `/api/reports/v1/reports/by-category` | `GERENTE` | Totais por categoria |
| `POST` | `/api/reports/v1/reports/export` | `GERENTE` | Solicita exportação em CSV ou PDF (`202`) |
| `GET` | `/api/reports/v1/reports/export/{jobId}` | `GERENTE` | Consulta situação da exportação |
| `GET` | `/api/reports/v1/reports/export/{jobId}/download` | `GERENTE` | Download autenticado do CSV |

Com `expor_swagger = true`, também são criadas as 6 rotas públicas de OpenAPI/Swagger UI (`/v3/api-docs`, `/v3/api-docs/{proxy+}` e `/swagger-ui/{proxy+}` de cada API). As portas internas `/actuator/*` nunca são expostas.

## Pré-requisitos e permissões IAM

- Plataforma [`infra/ecs/terraform`](../terraform) aplicada em `us-east-2` e arquivo `plataforma.json` gerado.
- Além de `ec2:*`, `logs:*` e `elasticloadbalancing:Describe*` já presentes na política do usuário Terraform, adicione:
  - `apigateway:*`
  - `iam:CreateServiceLinkedRole` para `ops.apigateway.amazonaws.com`

## Uso

```bash
terraform -chdir=infra/ecs/terraform output -json dados > infra/ecs/api-gateway/plataforma.json

cd infra/ecs/api-gateway
cp terraform.tfvars.example terraform.tfvars   # opcional: JWT na borda, Swagger, domínio customizado
terraform init
terraform plan -out apigw.tfplan
terraform apply apigw.tfplan
```

Se configurar `dominio_api` e `certificado_arn` (ACM em `us-east-2`), pegue o destino com `terraform output -raw custom_domain_target` e crie manualmente o registro `CNAME` no seu provedor DNS.

Antes do uso real, configure o backend S3 em `versions.tf`.

## Testes

```bash
terraform -chdir=infra/ecs/api-gateway test   # usa provider simulado: não precisa de conta AWS
```
