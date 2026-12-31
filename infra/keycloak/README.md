# Usuários de desenvolvimento

Valem somente no ambiente local. O realm é importado só na primeira vez.

| Usuário | Senha | Perfil | Empresa |
| :--- | :--- | :--- | :--- |
| `operador.a` | `operador.a-dev` | OPERADOR | A (`11111111-1111-4111-8111-111111111111`) |
| `gerente.a` | `gerente.a-dev` | GERENTE | A |
| `operador.b` | `operador.b-dev` | OPERADOR | B (`22222222-2222-4222-8222-222222222222`) |
| `gerente.b` | `gerente.b-dev` | GERENTE | B |

## Dados persistentes

Usuários, senhas, clientes e demais configurações ficam no volume `keycloak-dados` e continuam ao reiniciar ou recriar o contêiner, inclusive com `docker compose down`.

- **Apagam tudo:** `docker compose down -v` (com os dados de todos os bancos) ou remover o volume.
- **Mudanças em `realm-fluxo-caixa.json` ou na senha do `admin` em `infra/.env` não chegam a um volume existente.** Faça a mudança no console ou recomece do zero, o que apaga os usuários criados à mão:

```bash
docker compose -f infra/docker-compose.yml rm -sf keycloak
docker volume rm fluxo-caixa_keycloak-dados
docker compose -f infra/docker-compose.yml up -d --wait keycloak
```

## Página de login

O tema `fluxo-caixa` fica em `tema/login`: só cores, fonte e textos, sem copiar as páginas do Keycloak. Mudanças no CSS aparecem ao recarregar a página.

Em um volume criado antes do tema, ative-o no console, no realm `fluxo-caixa`: **Realm settings > Themes > Login theme** `fluxo-caixa` e **Localization > Internationalization** com `pt-BR` como padrão.

## Clientes

- `fluxo-caixa-web`: cliente do frontend, com Authorization Code e PKCE.
- `postman`: cliente para testes manuais, que troca usuário e senha por token. Não levar a outros ambientes.
- Console: https://localhost:9443, usuário `admin` e senha em `infra/.env` (`KEYCLOAK_ADMIN_PASSWORD`).
