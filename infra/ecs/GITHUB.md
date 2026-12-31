# Deploy no ECS pelo GitHub Actions

Todo deploy de contêiner no ECS sai daqui. O Terraform cria só a infraestrutura.

**O ambiente atual é o de homologação, sem aprovação:**

- **Aplicações:** a cada push na `main`, as cinco são implantadas sozinhas depois que o CI passa. O `producer-outbox-relay` espera a `core-api`, que aplica as migrations; se ela falhar, ele não é implantado. Se a `main` avançar antes do fim do CI, só o commit mais novo é implantado.
- **Bancos e serviços de apoio:** só pelo botão *Run workflow*, porque ficam fora do ar por alguns minutos.
- **Voltar a uma versão:** use *Run workflow* na aplicação e informe o commit. O próximo push na `main` implanta a versão nova de novo.

- **Reimplantar os quatro serviços Java de uma vez:** rode **UmbrellaApiDeploy**. Ele não inclui o frontend nem os bancos. O `producer-outbox-relay` espera a `core-api`; os outros rodam ao mesmo tempo. Se um falhar, use *Re-run failed jobs* ou o workflow só dele.

Em produção, a aprovação manual é obrigatória.

**Regra: cada contêiner tem o próprio workflow, que implanta só ele.** Não crie opções como "todos", listas de escolha nem `matrix`. Contêiner novo exige `deploy-ecs-<nome>.yml`; `infra/scripts/test_workflows_ecs.py` confere isso no CI. A única exceção é o `UmbrellaApiDeploy` (`umbrella-api-deploy.yml`), que reúne os serviços Java; serviço Java novo também entra nele. Os passos comuns ficam em `_ecs-app.yml` e `_ecs-conteiner.yml`, que não têm botão.

Em *Actions*, o nome é sempre **Deploy ECS - *contêiner***. Na primeira vez, siga esta ordem, esperando cada etapa terminar; dentro da etapa, podem rodar juntos:

| Etapa | Contêineres | Por quê |
| :--- | :--- | :--- |
| 1 | `postgres`, `mongo`, `rabbitmq`, `redis` (homologação) ou a tarefa `preparar-dados` (produção) | Os demais dependem deles |
| 2 | `keycloak` (homologação) | Usa o PostgreSQL |
| 3 | `core-api` | Aplica as migrations |
| 4 | `producer-outbox-relay`, `consumer-consolidation-data`, `reports-api`, `frontend` | O relay usa as tabelas criadas na etapa 3 |
| 5 (opcional) | `adot-collector` | Coleta métricas e rastreamento |

Pelo botão, implante só o que mudou. Se houver migration nova, a `core-api` vai antes do `producer-outbox-relay`.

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
| `ECS_SAIDAS_DADOS` | GitHub, ambiente `producao`; só para produção, com serviços gerenciados | Em `dados/`: `terraform output -json preparo` |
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

O repositório usa três ambientes, todos restritos à `main`:

| Ambiente | Uso | Aprovação manual |
| :--- | :--- | :--- |
| `aws` | Deploy na homologação | Não |
| `producao` | Deploy na produção, ainda não criada | **Sim** |
| `aws-infra` | Terraform ([detalhes](../../docs/terraform-actions.md)) | **Sim** |

Em *Settings → Environments → New environment*, para cada um:

1. Crie o ambiente **antes** de rodar um workflow que o use: o GitHub cria os que faltam sem proteção nenhuma.
2. Em *Deployment branches and tags*, permita só a `main`. **Não pule:** sem isso, outro branch poderia usar o acesso à AWS.
3. Em `producao` e `aws-infra`, inclua em *Required reviewers* quem aprova. Em `aws`, deixe vazio.
4. Em *Environment secrets* do `aws`, crie `AWS_ROLE_ARN`, `ECS_SAIDAS`, `ECS_AMBIENTE` e `ECS_SAIDAS_CONTEINERES`.

**Quando houver produção:** crie workflows próprios que usem o ambiente `producao`, com os segredos dela (`ECS_SAIDAS_DADOS` no lugar de `ECS_SAIDAS_CONTEINERES`) e uma role que aceite só esse ambiente (`terraform/github.tf` hoje aceita só o `aws`). Nunca aponte o ambiente `aws` para a produção.

Se a plataforma mudar no Terraform, atualize `ECS_SAIDAS`.

O acesso é criado por `terraform/github.tf`. Se a conta já tiver o provedor `token.actions.githubusercontent.com`, use `criar_provedor_github = false`. Para outro repositório, mude `github_sujeito`: repositórios criados depois de 15/07/2026 usam o formato com números, obtido com `gh api repos/DONO/REPO/actions/oidc/customization/sub`.
