# Deploy no ECS pelo GitHub Actions

O fluxo [`deploy-ecs.yml`](../../.github/workflows/deploy-ecs.yml) implanta uma ou todas as aplicações com o botão *Run workflow*. **Ainda não foi executado em uma conta AWS.** Antes dele, siga as etapas 1 a 3 do [README](README.md).

- **Sem chave da AWS no GitHub:** o fluxo recebe uma credencial temporária por OIDC. Não crie `AWS_ACCESS_KEY_ID` nem `AWS_SECRET_ACCESS_KEY`.
- **Só imagens testadas:** as aplicações Java vêm do GHCR, onde o CI publica o que passou nos testes. O frontend é reconstruído do mesmo commit, porque leva o endereço do login.
- **Se a nova versão falhar,** o ECS volta à anterior.

## Onde fica cada informação

| Informação | Onde guardar | Como obter |
| :--- | :--- | :--- |
| `AWS_ROLE_ARN` | GitHub, ambiente `aws` | `terraform output -raw github_role_arn` |
| `ECS_SAIDAS` | GitHub, ambiente `aws` | `terraform output -json deploy` |
| `ECS_AMBIENTE` | GitHub, ambiente `aws` | Conteúdo de `ambiente.env`: só endereços |
| Senhas das aplicações (tabela abaixo) | AWS Secrets Manager | `infra/scripts/ecs.py segredos --dados`, na sua máquina |
| Domínio, zona e certificado | `terraform.tfvars`, fora do Git | Route 53 e `infra/jwe` |

| Aplicação | Senhas |
| :--- | :--- |
| `core-api` | `CORE_API_DB_PASSWORD`, `CORE_MIGRACAO_PASSWORD` |
| `producer-outbox-relay` | `OUTBOX_RELAY_DB_PASSWORD`, `OUTBOX_RELAY_RABBITMQ_PASSWORD` e, em modo CDC, `OUTBOX_CDC_DB_PASSWORD` |
| `consumer-consolidation-data` | `CONSOLIDATION_MONGO_URI`, `CONSOLIDATION_RABBITMQ_PASSWORD` |
| `reports-api` | `REPORTS_MONGO_URI` e, com cache, `REDIS_PASSWORD` |

Os certificados internos (`TLS_CERTIFICADO` e `TLS_CHAVE`) são gerados pelo script.

## Configurar o GitHub

1. Em *Settings → Environments → New environment*, crie `aws`.
2. Em *Deployment branches and tags*, permita só a `main`. **Não pule:** sem isso, outro branch poderia usar o acesso à AWS.
3. Em *Required reviewers*, inclua quem aprova os deploys.
4. Em *Environment secrets*, crie `AWS_ROLE_ARN`, `ECS_SAIDAS` e `ECS_AMBIENTE`.

Se a plataforma mudar no Terraform, atualize `ECS_SAIDAS`.

O acesso é criado por `terraform/github.tf`. Se a conta já tiver o provedor `token.actions.githubusercontent.com`, use `criar_provedor_github = false`. Para outro repositório, mude `github_sujeito`: repositórios criados depois de 15/07/2026 usam o formato com números, obtido com `gh api repos/DONO/REPO/actions/oidc/customization/sub`.
