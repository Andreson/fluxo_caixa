# Quickstart: validar a gestão de usuários

Contrato em [contracts/users-api.yaml](./contracts/users-api.yaml); regras em [data-model.md](./data-model.md).

## Preparar

```bash
infra/scripts/preparar-ambiente.sh      # acrescenta o segredo do cliente de gestão a infra/.env
docker compose -f infra/docker-compose.yml --profile apps up -d --build --wait
infra/scripts/atualizar-realm.sh        # só para um volume do Keycloak já existente
```

`atualizar-realm.sh` mantém usuários e senhas.

## Testes automatizados

```bash
mvn -f backend/pom.xml verify -pl core-api -am
npm --prefix frontend test
PW_CHANNEL=chrome npm --prefix frontend run e2e
```

## Roteiro manual

Em `https://localhost:5173`, com os usuários de `infra/keycloak/README.md`.

| # | Passo | Resultado esperado |
| :---: | :--- | :--- |
| 1 | Entrar como `operador.a` | A área **Usuários** não aparece; abrir o endereço direto mostra acesso negado |
| 2 | Entrar como `gerente.a` e cadastrar `maria.teste` como Operador | A senha provisória aparece uma vez; ao fechar, não há como vê-la de novo |
| 3 | Repetir o cadastro com o mesmo nome de usuário | Recusado, indicando o campo |
| 4 | Entrar como `maria.teste` em uma janela anônima | O sistema exige uma senha nova antes de abrir |
| 5 | Registrar um lançamento como `maria.teste` | Aceito, na empresa A |
| 6 | Como `gerente.a`, desabilitar `maria.teste` com a janela dela aberta | Em até 5 minutos, nenhuma operação dela é aceita |
| 7 | Consultar os lançamentos | O registro dela continua, com o nome |
| 8 | Reabilitar e gerar nova senha | A senha anterior não entra; após a troca, ela vê quem redefiniu e quando |
| 9 | Tentar desabilitar `gerente.a`, o próprio usuário | Recusado com o motivo |
| 10 | Entrar como `gerente.b` e abrir **Usuários** | Só aparecem usuários da empresa B |

## Isolamento de falhas

```bash
docker compose -f infra/docker-compose.yml stop keycloak
```

Com uma sessão já aberta, registre um lançamento: deve ser aceito enquanto o acesso atual valer. A área **Usuários** deve informar a indisponibilidade em poucos segundos. Depois, religue com `start keycloak`.
