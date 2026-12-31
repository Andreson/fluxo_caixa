# ECS com Fargate

Alternativa ao Kubernetes, com as mesmas imagens, portas, variáveis e limites de escala de `infra/k8s`, que continua valendo. **Ainda não foi testado em uma conta AWS.**

| Pasta | Conteúdo |
| :--- | :--- |
| `terraform/` | VPC em duas zonas, cluster, ALB com TLS, WAF, ECR, permissões, segredos (sem valores), logs e bucket das exportações |
| `dados/` | RDS PostgreSQL, DocumentDB, Amazon MQ (RabbitMQ), ElastiCache (Redis) e a tarefa que cria usuários, permissões e filas |
| `ca/` | CAs públicas da AWS, exigidas pelo DocumentDB |
| `manifestos/<app>/` | `task-definition.json`, `service.json` e `autoscaling.json` |
| `../scripts/ecs.py` | Grava os segredos, envia as imagens e faz o deploy |

O Terraform muda pouco e não conhece a versão das aplicações. Cada deploy usa só o script.

`dados/` tem state próprio: alterar ou destruir a plataforma não atinge os bancos.

## O que não é criado aqui

- **Provedor de identidade**, com certificado público e o domínio do sistema entre os endereços de retorno. O token precisa trazer `aud` com `fluxo-caixa-api`, `empresa_id` e `roles`, como em `infra/keycloak`.

## Pré-requisitos

Terraform 1.11 ou superior, AWS CLI v2 autenticado, Docker, Python 3.9 ou superior, OpenSSL e uma zona pública no Route 53. As tarefas são ARM64: em uma máquina x86, a construção das imagens usa emulação e demora mais.

## 1. Criar a plataforma

O certificado público vem de `infra/jwe`, aplicado sem `cluster_eks`.

```bash
terraform -chdir=infra/jwe output -raw certificado_arn

cd infra/ecs/terraform
cp terraform.tfvars.example terraform.tfvars      # domínio, zona e certificado
terraform init
terraform plan -out ecs.tfplan
terraform apply ecs.tfplan
```

Antes do uso real, configure o backend S3 em `versions.tf`.

## 2. Criar os bancos, o RabbitMQ e o Redis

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
infra/scripts/ecs.py preparar-dados       # cria banco, usuários, permissões, exchanges e filas
```

Os dois comandos podem ser repetidos: senhas existentes não mudam. Para trocar uma, defina uma variável de ambiente com o nome dela, rode os dois de novo e faça um deploy; até o deploy terminar, a aplicação pode falhar ao abrir conexões. A senha do Redis é a exceção: ela é definida na criação do serviço.

Sem `--dados`, o `segredos` pede cada senha. As URIs do MongoDB precisam de usuário, senha e `tls=true`.

O certificado interno é autoassinado, porque o ALB cifra a conexão até a tarefa sem validar o certificado dela. Renove uma vez por ano com `ecs.py segredos --renovar-tls` e faça um deploy.

## 4. Implantar

```bash
infra/scripts/ecs.py imagens     # constrói o commit atual e envia ao ECR
infra/scripts/ecs.py deploy      # primeiro a core-api, por causa das migrations; depois as demais
```

- **Uma aplicação:** `ecs.py deploy reports-api`.
- **Voltar a uma versão:** `ecs.py deploy --versao <commit completo>`.
- **Se a nova versão falhar,** o ECS volta à anterior e o script termina com erro. As migrations não voltam: cada uma precisa ser compatível com a versão anterior.
- **Se faltar uma imagem,** nada muda.
- **O endereço do provedor de identidade entra na imagem do frontend.** Se `IDP_EMISSOR` mudar, é preciso um novo commit, porque o ECR não aceita trocar uma etiqueta existente.

Sem o Terraform na máquina do deploy, gere antes (e, para a etapa 3, `saidas-dados.json` com a saída `preparo` de `dados/`) `infra/ecs/saidas.json` com `terraform -chdir=infra/ecs/terraform output -json deploy > infra/ecs/saidas.json`. Ele tem prioridade sobre o state: gere de novo a cada mudança na plataforma.

## Diferenças em relação ao Kubernetes

- **Certificados:** o Fargate não monta segredos como arquivo. As APIs Java recebem o PEM por variável; no frontend, o contêiner `preparar` grava os arquivos.
- **Contêiner `preparar`:** roda como root por um instante, só para liberar o `/tmp`, porque os volumes do Fargate nascem sem permissão para outros usuários. A aplicação roda sem root, sem privilégios e com o disco só para leitura.
- **Métricas:** as portas de gestão só aceitam o ALB. Para o Prometheus de `infra/observabilidade`, libere o grupo dele.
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
terraform -chdir=infra/ecs/dados test                 # bancos, RabbitMQ e Redis, sem conta AWS (exige terraform init)
terraform -chdir=infra/ecs/terraform test             # plataforma, sem conta AWS (exige terraform init)
```

O preparo dos dados e as quatro aplicações Java foram testados em contêineres com PostgreSQL 17, MongoDB 8.0 com TLS e RabbitMQ 4.3. **O DocumentDB não é o MongoDB:** antes da produção, valide nele as transações e os índices do projeto.
