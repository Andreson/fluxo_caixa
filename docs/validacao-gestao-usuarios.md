# Validação da gestão de usuários

Roteiro do [quickstart](../specs/006-gestao-usuarios/quickstart.md), executado em 2026-12-31 no Compose local, com um volume do Keycloak já em uso e atualizado por `atualizar-realm.sh`.

| # | Cenário | Resultado |
| :---: | :--- | :--- |
| 1 | Operador na área **Usuários** | A área não aparece no menu; a API responde `403` |
| 2 | Cadastrar um Operador | Senha provisória exibida uma vez; some ao fechar |
| 3 | Repetir o cadastro | `409`, com o campo indicado |
| 4 | Primeiro acesso | O sistema exige uma senha nova antes de abrir |
| 5 | Lançamento do novo usuário | Aceito |
| 6 | Desabilitar com a janela aberta | Sessão encerrada na hora. Um acesso já emitido é recusado no máximo 300 s após a emissão |
| 7 | Lançamentos do usuário desabilitado | Continuam nos recentes, com o nome de quem registrou |
| 8 | Reabilitar e gerar nova senha | A anterior é recusada; após a troca, aparece quem redefiniu e quando, uma só vez |
| 9 | Desabilitar a si mesmo | `409`, com o motivo |
| 10 | Outra empresa | As listas não se misturam; agir sobre usuário de outra empresa responde `404` |

Os cenários 2, 4 a 8 são repetidos por `frontend/tests/e2e/usuarios.spec.ts`; os demais, por chamadas à API e testes de integração.

## Isolamento de falhas

| Teste | Resultado |
| :--- | :--- |
| Keycloak lento e, depois, parado, por 1 min | 120 de 120 lançamentos confirmados; a gestão respondeu `503` em até 4 s |
| 4 min sem consolidação e relatórios | 480 de 480 confirmados; diferença de R$ 0,00 em 7 s |

## Testes automatizados

| Conjunto | Resultado |
| :--- | :--- |
| `core-api` | 27 unitários e 138 de integração, com cobertura acima do mínimo |
| Frontend | 147 unitários e 26 no navegador, com acessibilidade em 360 e 1280 px |
| Postman, pasta 11 | As sete operações responderam como esperado |
| `verificar-logs.sh` | Nenhuma senha, nome, e-mail, token ou valor nos logs |

## Não verificado

- Kubernetes e ECS: só os testes dos manifestos, sem cluster nem conta AWS.
- Amazon Cognito: não implementado (U2).
- SC-001: o tempo de cadastro não foi medido com pessoas.
