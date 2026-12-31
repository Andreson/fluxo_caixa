# Bucket S3 das fotos de perfil (`image_profile`)

Módulo do bucket privado das fotos de perfil (spec `004-perfil-usuario`), em `us-east-2` e com state próprio (`fluxo-caixa/s3.tfstate`).

**Só aplique junto com a spec 004:** a `core-api` ainda não tem código para fotos.

As exportações em CSV e PDF **não** ficam aqui. Elas usam o bucket `<prefixo>-exportacoes-<conta>`, de [`infra/ecs/terraform/exportacoes.tf`](../ecs/terraform/exportacoes.tf), já configurado para a `reports-api`. Não crie um segundo bucket para elas.

## O que é criado

| Recurso | Nome |
| :--- | :--- |
| Bucket | `<prefixo>-image-profile-<conta>` (o S3 não aceita `_`) |
| Role da tarefa da `core-api`, só com leitura, gravação e exclusão de objetos desse bucket | `<prefixo>-core-api-s3` |
| Permissão para a role de deploy do GitHub usar essa role (`iam:PassRole`) | `passrole-core-api-s3` |
| Role para EKS, só com `cluster_eks` | `<prefixo>-eks-core-api-s3` |

## Segurança

- Acesso público bloqueado, ACLs desligadas, criptografia AES256 (ou KMS, com `kms_key_arn`) e só TLS.
- O S3 recusa links de envio com mais de 5 minutos (FR-015) e de leitura com mais de 15.
- CORS só para as origens HTTPS de `origens_cors`.
- Envios não confirmados, em `pendentes/`, expiram em 1 dia (FR-018). O versionamento fica desligado para a exclusão ser real.
- Sem chaves fixas: o acesso é pela role da tarefa.

## Falta na spec 004

1. Código de envio, conferência e leitura das fotos na `core-api`, gravando os envios em `pendentes/`.
2. Na definição de tarefa da `core-api`: `taskRoleArn`, `AWS_REGION` e `S3_IMAGE_PROFILE_BUCKET`, com os valores da saída `integracao_ecs`.
3. Endereço do bucket no `connect-src` da CSP do frontend.
4. Segundo bucket no MinIO e a rota dele no ambiente local.

## Uso

Pelo workflow [Terraform S3](../../.github/workflows/terraform-s3.yml). As variáveis `TF_ORIGENS_CORS` e `TF_PAPEL_GITHUB_DEPLOY` são obrigatórias; sem elas, ele para antes do plano. Veja o [guia](../../docs/terraform-actions.md).

Para testar sem conta AWS: `terraform -chdir=infra/s3 init -backend=false && terraform -chdir=infra/s3 test`.
