# Usuários de desenvolvimento

Valem somente no ambiente local. O realm é importado na criação do contêiner do Keycloak.

| Usuário | Senha | Perfil | Empresa |
| :--- | :--- | :--- | :--- |
| `operador.a` | `operador.a-dev` | OPERADOR | A (`11111111-1111-4111-8111-111111111111`) |
| `gerente.a` | `gerente.a-dev` | GERENTE | A |
| `operador.b` | `operador.b-dev` | OPERADOR | B (`22222222-2222-4222-8222-222222222222`) |
| `gerente.b` | `gerente.b-dev` | GERENTE | B |

- `fluxo-caixa-web`: cliente do frontend, com Authorization Code e PKCE.
- `postman`: cliente para testes manuais, que troca usuário e senha por token. Não levar a outros ambientes.
- Console: https://localhost:9443, usuário `admin` e senha em `infra/.env` (`KEYCLOAK_ADMIN_PASSWORD`).
