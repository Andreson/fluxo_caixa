# ECS com Fargate

Alternativa ao Kubernetes, com as mesmas imagens, portas, variáveis e limites de escala de `infra/k8s`, que continua valendo. **A homologação está no ar desde 2026-12-31**, com `terraform/`, `conteineres/` e `observabilidade/` ([diagrama](../../docs/diagrams/data/implantacao-homologacao.svg)). Os serviços gerenciados de `dados/` ainda não foram testados em uma conta AWS.

| Pasta | Conteúdo |
| :--- | :--- |
| `terraform/` | VPC em duas zonas, cluster, ALB com TLS, WAF, ECR, permissões, segredos (sem valores), logs e bucket das exportações |
| `dados/` | RDS PostgreSQL, DocumentDB, Amazon MQ (RabbitMQ), ElastiCache (Redis) e as permissões da tarefa que cria usuários e filas |
| `conteineres/` | **Só homologação:** os mesmos serviços e o Keycloak em contêineres no ECS, no lugar de `dados/` ([guia](conteineres/README.md)) |
| `observabilidade/` | Coletor OpenTelemetry (ADOT), alarmes, painéis e filtros de log; **no ar na homologação** ([guia](../../docs/observabilidade.md)) |
| `api-gateway/` | API Gateway na frente do ALB; **ainda não criado** ([guia](api-gateway/README.md)) |
| `ca/` | CAs públicas da AWS, exigidas pelo DocumentDB |
| `manifestos/<app>/` | `task-definition.json`, `service.json` e, nas aplicações, `autoscaling.json` |
| `../scripts/ecs.py` | Grava os segredos e, no GitHub Actions, faz o deploy das aplicações |
| `../scripts/ecs_conteineres.py` | O mesmo para os serviços de `conteineres/` |
| `../scripts/ecs_observabilidade.py` | Deploy do coletor, no GitHub Actions |

**Quem faz o quê:**

| Ferramenta | Responsabilidade |
| :--- | :--- |
| Terraform | Só infraestrutura: cluster, rede, ALB, volumes, registros de imagem, permissões, logs e bancos gerenciados |
| GitHub Actions | Todo deploy de contêiner: definições de tarefa, serviços, imagens e escala ([guia](GITHUB.md)) |
| `ecs.py` e `ecs_conteineres.py` | Na sua máquina, só gravam senhas e removem serviços; `imagens`, `deploy` e `preparar-dados` recusam rodar fora do GitHub Actions |

`dados/` tem state próprio: alterar ou destruir a plataforma não atinge os bancos.

## O que não é criado aqui

- **Provedor de identidade** (em homologação, `conteineres/` traz um Keycloak), com certificado público e o domínio do sistema entre os endereços de retorno. O token precisa trazer `aud` com `fluxo-caixa-api`, `empresa_id` e `roles`, como em `infra/keycloak`.

## Pré-requisitos

Terraform 1.11 ou superior, AWS CLI v2 autenticado, Docker, Python 3.9 ou superior e OpenSSL.

## 1. Criar a plataforma

O certificado público vem de `infra/jwe`, emitido em `us-east-2` ([só o certificado](../jwe/README.md#uso)). Espere o status `ISSUED` antes de continuar.

```bash
terraform -chdir=infra/jwe output -raw certificado_arn

cd infra/ecs/terraform
cp terraform.tfvars.example terraform.tfvars      # domínio e certificado
terraform init
terraform plan -out ecs.tfplan
terraform apply ecs.tfplan
```

Depois, obtenha o endereço do ALB com `terraform output -raw alb_dns_name` e crie manualmente um registro `CNAME` no seu provedor DNS apontando o domínio para esse endereço.

Antes do uso real, configure o backend S3 em `versions.tf`.

## 2. Criar os bancos, o RabbitMQ e o Redis

Em homologação, siga [`conteineres/README.md`](conteineres/README.md) no lugar das etapas 2 e 3 e volte na etapa 4.

```bash
terraform -chdir=infra/ecs/terraform output -json dados > infra/ecs/dados/plataforma.json

cd infra/ecs/dados
cp terraform.tfvars.example terraform.tfvars      # opcional: tamanhos e modo CDC
terraform init
terraform plan -out dados.tfplan
terraform apply dados.tfplan                      # demora: os serviços levam vários minutos para subir
```

| Serviço | Padrão (produção inicial) | Quem acessa |
| :--- | :--- | :--- |
| RDS PostgreSQL 17 | `db.t4g.medium` Multi-AZ, 50 GB | `core-api`, `producer-outbox-relay` |
| DocumentDB 5.0 | 2 × `db.t4g.medium` | `consumer-consolidation-data`, `reports-api` |
| Amazon MQ, RabbitMQ 4.3 | 1 × `mq.m7g.medium` | `producer-outbox-relay`, `consumer-consolidation-data` |
| ElastiCache, Redis 7.1 | 2 × `cache.t4g.micro` | `reports-api` |

- Tudo fica em rede privada, com TLS e criptografia em disco. Cada serviço só aceita as aplicações da tabela.
- Os dois bancos têm backup de 7 dias, proteção contra exclusão e cópia final ao serem apagados.
- **Senhas:** as de administrador ficam no Secrets Manager. No state há só a senha inicial do RabbitMQ, que deixa de valer na etapa 3.
- **Para usar serviços que já existem,** pule esta etapa, libere neles a saída `security_groups` da plataforma e crie usuários e filas como em `dados/preparar/`.

## 3. Informar endereços, gravar senhas e preparar os dados

```bash
cp infra/ecs/ambiente.env.example infra/ecs/ambiente.env   # fica fora do Git
terraform -chdir=infra/ecs/dados output -raw ambiente      # copie para o ambiente.env no lugar das linhas de mesmo nome

infra/scripts/ecs.py segredos --dados     # gera as senhas e os certificados internos
```

As senhas são gravadas da sua máquina para que o GitHub nunca tenha acesso a elas. Depois, [configure o GitHub](GITHUB.md) e rode, em *Actions*, **Deploy ECS - preparar-dados**, que cria banco, usuários, permissões, exchanges e filas.

Os dois passos podem ser repetidos: senhas existentes não mudam. Para trocar uma, defina uma variável de ambiente com o nome dela, repita os dois e faça um deploy; até o deploy terminar, a aplicação pode falhar ao abrir conexões. A senha do Redis é a exceção: ela é definida na criação do serviço.

Sem `--dados`, o `segredos` pede cada senha. As URIs do MongoDB precisam de usuário, senha e `tls=true`.

O certificado interno é autoassinado, porque o ALB cifra a conexão até a tarefa sem validar o certificado dela. Renove uma vez por ano com `ecs.py segredos --renovar-tls` e faça um deploy.

## 4. Implantar

Em *Actions*, cada aplicação tem o próprio workflow, **Deploy ECS - *aplicação***. Rode primeiro o da `core-api`, por causa das migrations, e depois os demais ([ordem completa](GITHUB.md)).

- **Os quatro serviços Java de uma vez:** workflow **UmbrellaApiDeploy**.
- **Voltar a uma versão:** informe o commit no campo *versao*.
- **Se a nova versão falhar,** o ECS volta à anterior e o fluxo termina com erro. As migrations não voltam: cada uma precisa ser compatível com a versão anterior.
- **Se faltar uma imagem,** nada muda.
- **O endereço do provedor de identidade entra na imagem do frontend.** Se `IDP_EMISSOR` mudar, é preciso um novo commit, porque o ECR não aceita trocar uma etiqueta existente.

## Diferenças em relação ao Kubernetes

- **Certificados:** o Fargate não monta segredos como arquivo. As APIs Java recebem o PEM por variável; no frontend, o contêiner `preparar` grava os arquivos.
- **Contêiner `preparar`:** roda como root por um instante, só para liberar o `/tmp`, porque os volumes do Fargate nascem sem permissão para outros usuários. A aplicação roda sem root, sem privilégios e com o disco só para leitura.
- **Métricas:** as portas de gestão só aceitam o ALB e o coletor de `observabilidade/`, que as envia ao CloudWatch. Os alertas de `infra/observabilidade` são para um Prometheus próprio, que não existe no ECS.
- **Memória:** relay e consolidação usam 1 GB, conforme a [estimativa de custos](../../docs/decisoes/custos-aws.md).
- **Modo CDC:** use `cdc = true` em `dados/`, aplique e reinicie o RDS se ele já existia. Depois defina `OUTBOX_TYPE=CDC`, repita a etapa 3 e faça um deploy.

## Remover

```bash
infra/scripts/ecs.py remover     # pede confirmação
```

Depois, em `dados/` e em seguida em `terraform/`, mude `protecao_exclusao` para `false`, aplique e rode `terraform destroy`. **Destruir `dados/` apaga os bancos;** resta a cópia final, se o destroy for concluído. Repositórios com imagens e o bucket com arquivos precisam ser esvaziados antes.

## Testes

```bash
python3 infra/scripts/test_ecs.py                     # manifestos e deploy, com a AWS simulada
python3 infra/scripts/test_ecs_conteineres.py         # o mesmo, para os contêineres de homologação
terraform -chdir=infra/ecs/conteineres test           # contêineres de homologação, sem conta AWS (exige terraform init)
terraform -chdir=infra/ecs/dados test                 # bancos, RabbitMQ e Redis, sem conta AWS (exige terraform init)
terraform -chdir=infra/ecs/terraform test             # plataforma, sem conta AWS (exige terraform init)
```

O preparo dos dados e as quatro aplicações Java foram testados em contêineres com PostgreSQL 17, MongoDB 8.0 com TLS e RabbitMQ 4.3. **O DocumentDB não é o MongoDB:** antes da produção, valide nele as transações e os índices do projeto.
