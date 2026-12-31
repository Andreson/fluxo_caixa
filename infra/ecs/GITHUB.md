# Deploy no ECS pelo GitHub Actions

Todo deploy de contêiner no ECS sai daqui, pelo botão *Run workflow*. O Terraform cria só a infraestrutura. **Ainda não foi executado em uma conta AWS.**

| Ordem | Fluxo | O que implanta |
| :--- | :--- | :--- |
| 1 | [Deploy AWS ECS - bancos e mensageria](../../.github/workflows/deploy-ecs-conteineres.yml) | Homologação: PostgreSQL, MongoDB, RabbitMQ, Redis e Keycloak. Produção: a tarefa `preparar-dados` |
| 2 | [Deploy AWS ECS](../../.github/workflows/deploy-ecs.yml) | As cinco aplicações |
| 3 (opcional) | [Deploy AWS ECS - observabilidade](../../.github/workflows/deploy-ecs-observabilidade.yml) | O coletor de métricas e rastreamento |

Antes, crie a infraestrutura e grave as senhas, conforme o [README](README.md).

- **Sem chave da AWS no GitHub:** o fluxo recebe uma credencial temporária por OIDC. Não crie `AWS_ACCESS_KEY_ID` nem `AWS_SECRET_ACCESS_KEY`.
- **Só imagens testadas:** as aplicações Java vêm do GHCR, onde o CI publica o que passou nos testes. O frontend é reconstruído do mesmo commit, porque leva o endereço do login.
- **Se a nova versão falhar,** o ECS volta à anterior.

## Onde fica cada informação

| Informação | Onde guardar | Como obter |
| :--- | :--- | :--- |
| `AWS_ROLE_ARN` | GitHub, ambiente `aws` | `terraform output -raw github_role_arn` |
| `ECS_SAIDAS` | GitHub, ambiente `aws` | `terraform output -json deploy` |
| `ECS_AMBIENTE` | GitHub, ambiente `aws` | Conteúdo de `ambiente.env`: só endereços |
| `ECS_SAIDAS_CONTEINERES` | GitHub, ambiente `aws`; só para homologação em contêineres | Em `conteineres/`: `terraform output -json conteineres` |
| `ECS_SAIDAS_DADOS` | GitHub, ambiente `aws`; só para produção, com serviços gerenciados | Em `dados/`: `terraform output -json preparo` |
| `ECS_SAIDAS_OBSERVABILIDADE` | GitHub, ambiente `aws`; só para o coletor | Em `observabilidade/`: `terraform output -json deploy` |
| Senhas das aplicações (tabela abaixo) | AWS Secrets Manager | `infra/scripts/ecs.py segredos --dados`, na sua máquina |
| Domínio e certificado | `terraform.tfvars`, fora do Git | `infra/jwe` |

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
4. Em *Environment secrets*, crie `AWS_ROLE_ARN`, `ECS_SAIDAS`, `ECS_AMBIENTE` e, conforme o caso, `ECS_SAIDAS_CONTEINERES` ou `ECS_SAIDAS_DADOS`.

Se a plataforma mudar no Terraform, atualize `ECS_SAIDAS`.

O acesso é criado por `terraform/github.tf`. Se a conta já tiver o provedor `token.actions.githubusercontent.com`, use `criar_provedor_github = false`. Para outro repositório, mude `github_sujeito`: repositórios criados depois de 15/07/2026 usam o formato com números, obtido com `gh api repos/DONO/REPO/actions/oidc/customization/sub`.
