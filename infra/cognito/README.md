# Amazon Cognito (equivalente ao Keycloak local)

Terraform para criar e configurar um User Pool no **Amazon Cognito** espelhando as configurações e o primeiro import de usuários de [`infra/keycloak/realm-fluxo-caixa.json`](../keycloak/realm-fluxo-caixa.json).

| Arquivo | O que cria |
| :--- | :--- |
| `cognito.tf` | User Pool (`ESSENTIALS`), domínio Managed Login v2, grupos `OPERADOR` e `GERENTE`, cliente web (PKCE) e cliente `postman` opcional |
| `lambda.tf` e `lambda/claims.py` | Trigger Pre Token Generation `V2_0` que replica os mappers de `empresa_id`, `roles` e `preferred_username` no ID e Access Token |
| `usuarios.tf` e `usuarios-iniciais.json` | Import inicial opcional dos 4 usuários de referência (`operador.a`, `gerente.a`, `operador.b`, `gerente.b`), sem senhas no Git |
| `outputs.tf` | `user_pool_id`, `idp_emissor`, `idp_jwks_uri`, `frontend_client_id`, `login_url` e trecho `ambiente` |

## Mapeamento Keycloak → Cognito

| Keycloak (`realm-fluxo-caixa.json`) | AWS Cognito (`infra/cognito`) |
| :--- | :--- |
| `registrationAllowed = false` | `allow_admin_create_user_only = true` |
| `defaultSignatureAlgorithm = RS256` | Padrão do Cognito (RS256 via JWKS) |
| `accessTokenLifespan = 240` (4 min) | `access_token_validity = 15` (`minutes`); **não atende** ao bloqueio de usuário em até 5 minutos e precisa ser revisto antes do uso |
| `ssoSessionIdleTimeout = 1800` (30 min) | `refresh_token_validity = 60` (`minutes`) |
| Roles `OPERADOR` e `GERENTE` | Grupos `OPERADOR` e `GERENTE` |
| Atributo `empresa_id` (somente admin edita) | Atributo `custom:empresa_id` (UUID 36 chars, `write_attributes = []`) |
| Protocol mappers (`empresa_id`, `roles`) | Lambda Pre Token Generation `V2_0` (`lambda/claims.py`) |
| Cliente `fluxo-caixa-web` (Authorization Code + PKCE) | App Client `<prefixo>-web` público (`code`, sem secret) |
| Cliente `postman` (Direct Access Grants, dev) | App Client `postman` (`ALLOW_USER_PASSWORD_AUTH`, desabilitado por padrão) |
| 4 usuários iniciais (`operador.a`, `gerente.a`, `operador.b`, `gerente.b`) | `usuarios-iniciais.json` (`importar_usuarios_iniciais = true`) |

## Pré-requisitos e permissões IAM

- Terraform 1.11 ou superior, AWS CLI autenticado e Python 3.9+.
- Além das permissões de `iam:*` (no prefixo `fluxo-caixa-*`) e `logs:*` já existentes na política do usuário Terraform, adicione:
  - `cognito-idp:*`
  - `lambda:*`

## Uso

```bash
cd infra/cognito
cp terraform.tfvars.example terraform.tfvars   # ajuste origens_frontend (HTTPS)
terraform init
terraform plan -out cognito.tfplan
terraform apply cognito.tfplan
```

Para fazer o primeiro import dos 4 usuários de referência (sem gravar senha em arquivo):

```bash
export TF_VAR_senha_temporaria_inicial='SuaSenhaForte#2027'
terraform plan -var='importar_usuarios_iniciais=true' -out cognito.tfplan
terraform apply cognito.tfplan
```

Por padrão (`definir_senha_permanente = false`), as senhas são criadas como temporárias e o usuário troca no primeiro login. Para homologação, se quiser pular a troca inicial, passe também `-var='definir_senha_permanente=true'`.

Para preencher `infra/ecs/ambiente.env`, use:

```bash
terraform output -raw ambiente
```

Antes do uso real, configure o backend S3 em `versions.tf`.

## Pontos de compatibilidade com o código atual

O Cognito tem três diferenças em relação ao Keycloak que exigem atenção antes de apontar as aplicações para ele:

1. **`aud` vs `client_id` no Access Token:** o Cognito não inclui a claim `aud` no Access Token (usa `client_id`) e a trigger `V2_0` não permite adicionar `aud`. Para `core-api` e `reports-api` aceitarem tokens do Cognito sem responder `401`, será preciso ajustar `JwtConfig.java` para validar `client_id` quando `aud` estiver ausente e configurar `JWT_AUDIENCIA` com a saída `frontend_client_id`.
2. **`VITE_OIDC_CLIENT_ID` e CSP no frontend:** o Cognito gera o `client_id` automaticamente (não usa `fluxo-caixa-web`). O arquivo `frontend/src/auth/oidc.ts` já lê `VITE_OIDC_CLIENT_ID`, mas `frontend/Dockerfile` e `infra/scripts/ecs.py` ainda passam apenas `VITE_OIDC_AUTHORITY` — será preciso passar `VITE_OIDC_CLIENT_ID` no build e liberar também `login_url` (`*.auth.<regiao>.amazoncognito.com`) no CSP do `frontend/nginx.conf`.
3. **Logout OIDC:** o discovery do Cognito não expõe o `end_session_endpoint` padrão com `id_token_hint` (usa `/logout?client_id=...&logout_uri=...`). O frontend já limpa a sessão local; para encerrar também a sessão no Managed Login, é necessário redirecionar para `/logout`.

## Testes

```bash
python3 -m unittest -v infra/cognito/lambda/test_claims.py
terraform -chdir=infra/cognito test   # usa providers simulados: não precisa de conta AWS
```
