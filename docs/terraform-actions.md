# Provisionar a infraestrutura AWS pelo GitHub Actions

Cada pasta com Terraform tem o próprio workflow, disparado só pelo botão *Run workflow* na `main`. Todos usam o ambiente `aws-infra` (com aprovação), entram na AWS por OIDC com credencial temporária e guardam o state no S3.

| Workflow | Pasta | State (`S3`) | Depende de |
| :--- | :--- | :--- | :--- |
| [Terraform JWE e certificado](../.github/workflows/terraform-jwe.yml) | `infra/jwe` | `fluxo-caixa/jwe.tfstate` | — |
| [Terraform ECS - plataforma](../.github/workflows/terraform-ecs-plataforma.yml) | `infra/ecs/terraform` | `fluxo-caixa/ecs.tfstate` | JWE (certificado emitido no ACM) |
| [Terraform ECS - bancos e mensageria](../.github/workflows/terraform-ecs-dados.yml) | `infra/ecs/dados` | `fluxo-caixa/dados.tfstate` | plataforma |
| [Terraform ECS - contêineres (homologação)](../.github/workflows/terraform-ecs-conteineres.yml) | `infra/ecs/conteineres` | `fluxo-caixa/conteineres.tfstate` | plataforma |
| [Terraform ECS - API Gateway](../.github/workflows/terraform-ecs-api-gateway.yml) | `infra/ecs/api-gateway` | `fluxo-caixa/api-gateway.tfstate` | plataforma |
| [Terraform ECS - observabilidade](../.github/workflows/terraform-ecs-observabilidade.yml) | `infra/ecs/observabilidade` | `fluxo-caixa/observabilidade.tfstate` | plataforma |
| [Terraform Cognito](../.github/workflows/terraform-cognito.yml) | `infra/cognito` | `fluxo-caixa/cognito.tfstate` | — |
| [Terraform S3](../.github/workflows/terraform-s3.yml) | `infra/s3` | `fluxo-caixa/s3.tfstate` | `plataforma` (role de deploy) |

## Pré-requisitos (uma vez)

1. **Ambiente `aws-infra` no GitHub:** é só do Terraform. O deploy da homologação usa o `aws`, sem aprovação. Mantenha em *Deployment branches and tags* só a `main` e *Required reviewers* com quem aprova.
2. **Bucket do state e role do Terraform:** ficam em `infra/terraform-github`. Aplique uma vez, na sua máquina, com um usuário **administrador** da conta; os workflows dependem deles e não podem criá-los. O provedor OIDC do GitHub precisa existir (é criado por `infra/ecs/terraform`).
   ```bash
   terraform -chdir=infra/terraform-github init
   terraform -chdir=infra/terraform-github apply
   ```
   O state deste módulo fica só na sua máquina: guarde-o.
3. **Segredos no ambiente `aws-infra`:**

   | Segredo | Valor |
   | :--- | :--- |
   | `TF_STATE_BUCKET` | `terraform -chdir=infra/terraform-github output -raw bucket_state` |
   | `TF_AWS_ROLE_ARN` | `terraform -chdir=infra/terraform-github output -raw role_arn` |

   Não reutilize `AWS_ROLE_ARN`, que é do deploy e só publica imagens e serviços. Não crie chaves fixas (`AWS_ACCESS_KEY_ID`/`AWS_SECRET_ACCESS_KEY`).
4. **Levar o state atual para o S3:** obrigatório para tudo que já foi criado na sua máquina. Sem isso, o Terraform tentaria criar tudo de novo. Veja a próxima seção.

A role só aceita o ambiente `aws-infra` deste repositório. Repositórios criados depois de 15/07/2026 usam o formato com números; para outro repositório, mude `github_sujeito` com o valor de `gh api repos/DONO/REPO/actions/oidc/customization/sub`.

## Levar o state para o S3

Uma vez por módulo já aplicado, a partir da raiz do repositório:

| Módulo | `CHAVE` |
| :--- | :--- |
| `infra/jwe` | `jwe` |
| `infra/ecs/terraform` | `ecs` |
| `infra/ecs/conteineres` | `conteineres` |

```bash
MODULO=infra/ecs/terraform CHAVE=ecs
cp "$MODULO/terraform.tfstate" ~/"tfstate-$CHAVE-antes-do-s3.json"   # cópia de segurança; contém dados sensíveis
cat > "$MODULO/backend_override.tf" <<EOF
terraform {
  backend "s3" {
    bucket       = "$(terraform -chdir=infra/terraform-github output -raw bucket_state)"
    key          = "fluxo-caixa/$CHAVE.tfstate"
    region       = "us-east-2"
    encrypt      = true
    use_lockfile = true
  }
}
EOF
terraform -chdir="$MODULO" init -migrate-state
terraform -chdir="$MODULO" state list | wc -l   # precisa ser maior que zero
```

Depois, rode o workflow com a ação `plan`. O esperado é *No changes*. O `backend_override.tf` fica fora do Git; mantenha-o para a sua máquina usar o mesmo state.

## Variáveis

As variáveis não sensíveis ficam em *Environment variables* do ambiente `aws-infra`; o nome é `TF_` + o nome da variável do Terraform em maiúsculas (ex.: `dominio` → `TF_DOMINIO`). Listas, números, booleanos e objetos seguem a sintaxe HCL, em uma linha:

```text
TF_JWE_KIDS            = ["2027-01"]
TF_ORIGENS_FRONTEND    = ["https://app.suaempresa.com.br"]
TF_PROTECAO_EXCLUSAO  = false
TF_LIMIARES            = { erro_5xx_pct = 1.0, outbox_espera_max_s = 30 }
```

Variável vazia ou ausente usa o padrão do Terraform. As marcadas como obrigatórias precisam existir no ambiente `aws-infra`; o workflow falha antes do `terraform plan` se faltarem.

| Workflow | Obrigatórias | Opcionais |
| :--- | :--- | :--- |
| JWE e certificado | `TF_DOMINIO` | `TF_JWE_KIDS`, `TF_JWE_KID_ATIVO`, `TF_PREFIXO`, `TF_JWE_MODO`, `TF_CLUSTER_EKS`, `TF_NAMESPACE`, `TF_SERVICOS_TLS`, `TF_INSTALAR_CERT_MANAGER`, `TF_INSTALAR_EXTERNAL_SECRETS` |
| ECS - plataforma | `TF_DOMINIO`, `TF_CERTIFICADO_ARN` | `TF_PREFIXO`, `TF_CIDR`, `TF_NAT_POR_ZONA`, `TF_LIMITE_REQUISICOES`, `TF_RETENCAO_LOGS_DIAS`, `TF_PROTECAO_EXCLUSAO`, `TF_GITHUB_SUJEITO`, `TF_CRIAR_PROVEDOR_GITHUB` |
| ECS - bancos e mensageria | — | `TF_POSTGRES_CLASSE`, `TF_POSTGRES_MULTI_AZ`, `TF_POSTGRES_ARMAZENAMENTO_GB`, `TF_CDC`, `TF_DOCUMENTDB_CLASSE`, `TF_DOCUMENTDB_INSTANCIAS`, `TF_RABBITMQ_CLASSE`, `TF_RABBITMQ_CLUSTER`, `TF_CRIAR_REDIS`, `TF_REDIS_CLASSE`, `TF_REDIS_NOS`, `TF_RETENCAO_BACKUP_DIAS`, `TF_PROTECAO_EXCLUSAO` |
| ECS - contêineres | — | — |
| ECS - API Gateway | — | `TF_ORIGENS_CORS`, `TF_JWT_EMISSOR`, `TF_JWT_AUDIENCIAS`, `TF_EXPOR_SWAGGER`, `TF_DOMINIO_API`, `TF_CERTIFICADO_ARN`, `TF_LIMITE_TAXA`, `TF_LIMITE_RAJADA`, `TF_RETENCAO_LOGS_DIAS` |
| ECS - observabilidade | — | `TF_NAMESPACE_METRICAS`, `TF_IMAGEM_ADOT`, `TF_INTERVALO_COLETA`, `TF_RETENCAO_LOGS_DIAS`, `TF_HABILITAR_ALARMES_DADOS`, `TF_HABILITAR_ALARMES_REDIS`, `TF_API_GATEWAY_ID`, `TF_ALB_ARN_SUFFIX`, `TF_LIMIARES` |
| Cognito | `TF_ORIGENS_FRONTEND` | `TF_PREFIXO`, `TF_DOMINIO_PREFIXO`, `TF_HABILITAR_CLIENTE_POSTMAN`, `TF_IMPORTAR_USUARIOS_INICIAIS`, `TF_ARQUIVO_USUARIOS`, `TF_DEFINIR_SENHA_PERMANENTE`, `TF_RETENCAO_LOGS_DIAS`, `TF_PROTECAO_EXCLUSAO` |
| S3 | `TF_ORIGENS_CORS`, `TF_PAPEL_GITHUB_DEPLOY` | `TF_PREFIXO`, `TF_SUFIXO_BUCKET_IMAGE_PROFILE`, `TF_RETENCAO_PENDENTES_IMAGE_PROFILE_DIAS`, `TF_VALIDADE_UPLOAD_IMAGE_PROFILE_SEGUNDOS`, `TF_VALIDADE_LEITURA_IMAGE_PROFILE_SEGUNDOS`, `TF_VERSIONAMENTO_IMAGE_PROFILE`, `TF_KMS_KEY_ARN`, `TF_PROTECAO_EXCLUSAO`, `TF_CLUSTER_EKS`, `TF_NAMESPACE` |

**Para manter o ambiente de homologação como está**, crie também `TF_NAT_POR_ZONA=false` e `TF_PROTECAO_EXCLUSAO=false`. Sem elas, o Terraform cria um segundo NAT, que é cobrado.

**JWE:** deixe `TF_JWE_KIDS` e `TF_JWE_KID_ATIVO` vazias para criar só o certificado; as chaves são do segundo MVP. Depois de criá-las, não esvazie essas variáveis: isso agendaria a exclusão das chaves.

Segredos opcionais do ambiente `aws-infra`. Não os crie como variáveis, porque o repositório e os logs são públicos:

| Segredo | Uso |
| :--- | :--- |
| `TF_EMAILS_ALERTA_CRITICO`, `TF_EMAILS_ALERTA_AVISO` | E-mails dos alertas, no formato `["a@empresa.com", "b@empresa.com"]` |
| `TF_WEBHOOK_ALERTA_CRITICO` | Endereço HTTPS que recebe os alertas críticos |
| `TF_SENHA_TEMPORARIA_INICIAL` | Senha dos usuários iniciais do Cognito; só com `TF_IMPORTAR_USUARIOS_INICIAIS=true` |

## Como executar

1. Em *Actions*, escolha o workflow do recurso.
2. Clique em *Run workflow* na `main`, escolha a ação e rode.
   - **`plan`**: só calcula e mostra o plano; não altera nada.
   - **`apply`**: calcula o plano e o aplica na mesma execução. **A sua aprovação vem antes do plano**, então rode `plan` antes e leia o resultado. O workflow para sem mudar nada nestes casos, até você digitar a frase no campo *confirmar*:

     | Situação | Frase |
     | :--- | :--- |
     | O state está vazio (primeira criação, ou o state não foi levado para o S3) | `CRIAR <recurso>` |
     | O plano exclui ou recria algo | `EXCLUIR <recurso>` |
   - **`destroy`**: exige digitar `DESTRUIR <recurso>` no campo *confirmar* (ex.: `DESTRUIR ecs-dados`).
3. Aprove o job no ambiente `aws-infra`, quando solicitado.
4. Depois de `apply`, as saídas aparecem no log do passo *Mostrar as saídas*, com o número da conta mascarado.
5. Se a plataforma, os contêineres, os dados ou a observabilidade mudaram, atualize os segredos `ECS_SAIDAS*` usados pelo deploy ([GITHUB.md](../infra/ecs/GITHUB.md)).

Ordem de criação: **JWE** → **ECS plataforma** → **dados** ou **conteineres** → **API Gateway** e **observabilidade**; **Cognito** é independente. Use **dados** (produção) ou **conteineres** (homologação), não os dois.

Para destruir, faça o inverso: dependentes primeiro, plataforma depois. Antes de destruir a plataforma, o `destroy` falha se ainda houver serviços no cluster ou imagens nos repositórios do ECR: remova-os. Ela também apaga o provedor OIDC, e a partir daí nenhum workflow entra na AWS; recriá-la exige rodar o Terraform na sua máquina. Recursos com `protecao_exclusao = true` (padrão em Cognito, plataforma e dados) exigem `TF_PROTECAO_EXCLUSAO=false` aplicado antes do `destroy`.

## O que os workflows fazem

- Geram no runner o `backend_override.tf` com o backend S3 (`bucket`, `key`, `encrypt` e `use_lockfile`), então o state nunca fica no repositório nem na máquina do runner.
- Rodam `terraform fmt -check`, `init`, `validate`, `plan` e `apply` do plano salvo, depois da trava `infra/scripts/conferir_plano.py`, com `TF_IN_AUTOMATION` e `TF_INPUT=false`.
- Nos stacks que dependem da plataforma (`dados`, `conteineres`, `api-gateway`, `observabilidade`), leem `terraform output -json dados` do state da plataforma e gravam `plataforma.json` na pasta do stack — não é mais preciso copiar o arquivo à mão.
- Usam `concurrency` por recurso, sem cancelar uma execução em andamento, e só rodam na `main`.
- Não registram variáveis sensíveis: os valores vêm de `vars`/`secrets` do ambiente `aws-infra` e são passados como `TF_VAR_*` apenas para o processo do Terraform.

Se algum arquivo `.tf` estiver fora do padrão, o passo de formatação falha; rode `terraform fmt -recursive infra` e faça commit.

Os testes dos workflows e da trava ficam em `infra/scripts/test_terraform_actions.py` e rodam no CI.
