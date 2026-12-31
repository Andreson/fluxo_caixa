# Bancos em contêineres (homologação)

PostgreSQL, MongoDB, RabbitMQ, Redis e Keycloak no ECS Fargate, no lugar dos serviços gerenciados de [`../dados`](../dados). **No ar desde 2026-12-31**, em Ohio, e testado do lançamento ao relatório ([resultados](../../../docs/validacao-mvp.md#homologação-na-aws)).

> **Só para homologação.** Há uma tarefa de cada serviço, sem réplica: uma atualização ou falha deixa o serviço fora do ar por alguns minutos. Os dados ficam no EFS, um disco de rede que o MongoDB não recomenda. Em produção, use `../dados`.

| Serviço | Manifestos | Dados |
| :--- | :--- | :--- |
| PostgreSQL 17 | `../manifestos/postgres` | EFS |
| MongoDB 8.0, replica set de um nó | `../manifestos/mongo` | EFS |
| RabbitMQ 4.1 | `../manifestos/rabbitmq` | EFS |
| Redis 8 | `../manifestos/redis` | Nenhum: é só cache |
| Keycloak | `../manifestos/keycloak` e `infra/keycloak/Dockerfile` | Banco `keycloak`, no PostgreSQL |

O MinIO não vem para cá: na AWS, os arquivos exportados vão para o S3, já criado em `../terraform`.

- **Rede:** nada é público, exceto o login do Keycloak, em `https://<domínio>/auth`. O console e a API de administração não são expostos: a `core-api` usa a API pelo nome interno, para a gestão de usuários. Cada serviço só aceita as aplicações que o usam.
- **TLS:** todas as conexões são cifradas, com certificados de uma CA criada só para esta instalação.
- **Senhas:** são geradas pelo script e ficam no Secrets Manager. Os contêineres leem as mesmas das aplicações.
- **Usuários, permissões e filas:** o contêiner `preparar` cria os dos bancos a cada partida; o RabbitMQ carrega `infra/rabbitmq/definitions.json`.

## Implantar

Depois da etapa 1 do [README](../README.md) (plataforma) e no lugar da etapa de `dados/`:

```bash
terraform -chdir=infra/ecs/terraform output -json dados > infra/ecs/conteineres/plataforma.json
terraform -chdir=infra/ecs/conteineres init
terraform -chdir=infra/ecs/conteineres apply

infra/scripts/ecs_conteineres.py segredos                            # senhas e certificados
infra/scripts/ecs_conteineres.py ambiente > infra/ecs/ambiente.env   # endereços e CA pública; substitui o arquivo
```

Depois, [configure o GitHub](../GITHUB.md), com o segredo `ECS_SAIDAS_CONTEINERES`, e rode em *Actions* o workflow de cada contêiner, na [ordem do guia](../GITHUB.md): bancos, `keycloak`, `core-api` e as demais aplicações.

O Terraform não cria nem altera contêineres.

## Usuários de teste

São os de `infra/keycloak/README.md`, com uma senha inicial gerada, igual para todos. Ela deixa de valer para quem a trocar. Para vê-la:

```bash
aws secretsmanager get-secret-value --secret-id fluxo-caixa/conteineres/keycloak --query SecretString --output text | jq -r .SENHA_USUARIOS
```

O realm é importado só na primeira partida.

## Acessar os bancos

Para consultar o PostgreSQL e o MongoDB pelo DataGrip, use a ponte de [`../../bastionhost`](../../bastionhost/README.md).

## Cuidados

- **Cada deploy reinicia o serviço,** porque nunca há duas tarefas sobre os mesmos dados. Faça só o do serviço que mudou.
- **Modo CDC:** mude `OUTBOX_TYPE` para `CDC` no `ambiente.env` e faça o deploy do `postgres` e, depois, do `producer-outbox-relay`.
- **Empresas de teste:** `DADOS_DE_TESTE=true` cria as mesmas do ambiente local. Sem elas, nenhum usuário consegue lançar.
- **Certificados** valem 397 dias. Para renovar: `segredos --renovar-tls`, gere de novo o `ambiente.env` e faça o deploy dos contêineres e das aplicações.
- **Senhas já aplicadas:** as dos administradores do PostgreSQL e do MongoDB só valem na criação dos dados. Não as troque no Secrets Manager.
- **Backup:** o EFS tem cópia diária pelo AWS Backup.
- **`terraform destroy` apaga os dados.** Antes, remova os serviços com `ecs_conteineres.py remover`.
