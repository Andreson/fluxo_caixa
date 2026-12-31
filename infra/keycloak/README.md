# Usuários de desenvolvimento

São só para desenvolvimento e teste: nunca os use em produção. O realm é importado só na primeira vez.

| Usuário | Senha | Perfil | Empresa |
| :--- | :--- | :--- | :--- |
| `operador.a` | `operador.a-dev` | OPERADOR | A (`11111111-1111-4111-8111-111111111111`) |
| `gerente.a` | `gerente.a-dev` | GERENTE | A |
| `operador.b` | `operador.b-dev` | OPERADOR | B (`22222222-2222-4222-8222-222222222222`) |
| `gerente.b` | `gerente.b-dev` | GERENTE | B |

## Dados persistentes

Usuários, senhas, clientes e demais configurações ficam no volume `keycloak-dados` e continuam ao reiniciar ou recriar o contêiner, inclusive com `docker compose down`.

- **Apagam tudo:** `docker compose down -v` (com os dados de todos os bancos) ou remover o volume.
- **Volume anterior à gestão de usuários:** rode `infra/scripts/atualizar-realm.sh`. Ele aplica a política de senha, o acesso de 4 minutos, os grupos e o cliente de gestão, mantém usuários e senhas e pode ser repetido.
- **Outras mudanças em `realm-fluxo-caixa.json` ou na senha do `admin` em `infra/.env` não chegam a um volume existente.** Faça a mudança no console ou recomece do zero, o que apaga os usuários criados à mão:

```bash
docker compose -f infra/docker-compose.yml rm -sf keycloak
docker volume rm fluxo-caixa_keycloak-dados
docker compose -f infra/docker-compose.yml up -d --wait keycloak
```

## Página de login

O tema `fluxo-caixa` fica em `tema/login`: só cores, fonte, ícones e textos, sem copiar as páginas do Keycloak. O frontend abre esta página direto, sem tela intermediária; a senha só é digitada nela. Mudanças no CSS aparecem ao recarregar a página.

Em um volume criado antes do tema, ative-o no console, no realm `fluxo-caixa`: **Realm settings > Themes > Login theme** `fluxo-caixa` e **Localization > Internationalization** com `pt-BR` como padrão.

## Regras de acesso

- **Perfil:** vem do grupo `OPERADOR` ou `GERENTE`, não de um papel direto. A empresa vem do atributo `empresa_id`.
- **Senha:** 12 caracteres ou mais, diferente do nome de usuário e da senha anterior. As de desenvolvimento, menores, entram pelo arquivo do realm.
- **Token:** vale 4 minutos. Com os 60 segundos de tolerância das APIs, um usuário desabilitado perde o acesso em até 5. Não há sessão offline.
- **Novos usuários:** pela tela **Usuários**, como Gerente. Pelo console, a regra de manter um Gerente ativo não é aplicada.

## Clientes

- `fluxo-caixa-gestao`: usado só pela `core-api` para gerir usuários deste realm, com o segredo `IDP_GESTAO_SEGREDO`.
- `fluxo-caixa-web`: cliente do frontend, com Authorization Code e PKCE.
- `postman`: cliente para testes manuais, que troca usuário e senha por token. Não levar a outros ambientes.
- Console: https://localhost:9443, usuário `admin` e senha em `infra/.env` (`KEYCLOAK_ADMIN_PASSWORD`).
