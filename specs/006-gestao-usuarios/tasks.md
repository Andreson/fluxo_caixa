# Tasks: Gestão de Usuários pelo Gerente

**Input**: documentos de `/specs/006-gestao-usuarios/`

**Prerequisites**: plan.md, spec.md, research.md (U1 a U10), data-model.md, contracts/users-api.yaml, quickstart.md

**Tests**: obrigatórios (constituição, Princípio V). Escrever os testes de cada fase primeiro e vê-los falhar.

## Format: `[ID] [P?] [Story] Description`

- **[P]**: pode rodar em paralelo, pois usa arquivos diferentes e não depende de tarefa incompleta da mesma fase
- **[Story]**: história atendida (US1 a US3)
- Restrições citadas como `Usuário.campo` e `senha_provisoria.campo` estão definidas em [data-model.md](./data-model.md)

---

## Phase 1: Setup

**Purpose**: provedor de identidade pronto para a gestão

- [X] T001 Adicionar ao realm os grupos `OPERADOR` e `GERENTE` com o papel de mesmo nome, o cliente `fluxo-caixa-gestao` com segredo por variável, a política de senha (U9) e `accessTokenLifespan` de 240 s (U4), e mover os usuários de teste para os grupos, em infra/keycloak/realm-fluxo-caixa.json
- [X] T002 [P] Gerar `IDP_GESTAO_SEGREDO` em infra/scripts/preparar-ambiente.sh, também quando infra/.env já existe, sem trocar os valores atuais
- [X] T003 Criar infra/scripts/atualizar-realm.sh, que aplica T001 a um volume existente, mantém usuários e senhas e pode ser repetido (U5)
- [X] T004 Passar `IDP_ADMIN_URL`, `IDP_GESTAO_CLIENTE` e `IDP_GESTAO_SEGREDO` à core-api, e o segredo ao Keycloak, em infra/docker-compose.yml, infra/scripts/run-core-api.sh e infra/scripts/run-backend.sh

**Checkpoint**: em um volume novo e em um atualizado pelo script, os usuários de teste entram e o token traz `roles`, `empresa_id` e `sub` como antes.

---

## Phase 2: Foundational

**Purpose**: integração com o provedor, controle das senhas e lista de usuários, usados por todas as histórias

**⚠️ CRITICAL**: nenhuma história começa antes desta fase

### Testes

- [X] T005 Criar a base de testes com o Keycloak 26.8.4 real e o realm do projeto, reutilizando um só contêiner por execução, em backend/core-api/src/test/java/br/com/fluxocaixa/core/IdentidadeBase.java
- [X] T006 Testar contra o Keycloak real: criação com grupo, atributo e senha em uma chamada; papel do grupo na claim `roles`; atributos preservados após alteração; filtro por empresa; renovação recusada após desabilitar, em backend/core-api/src/test/java/br/com/fluxocaixa/core/infrastructure/KeycloakUsuariosIT.java
- [X] T007 [P] Testar que provedor parado ou lento devolve `ProvedorIndisponivelException` em até 2 s por chamada e que a terceira operação simultânea é recusada, em backend/core-api/src/test/java/br/com/fluxocaixa/core/infrastructure/ProvedorIndisponivelIT.java
- [X] T008 [P] Testar a V7: restrições, índice único de senha pendente e permissões do usuário `core_api`, em backend/core-api/src/test/java/br/com/fluxocaixa/core/MigrationsIT.java
- [X] T009 Testar `GET /v1/users`: só a própria empresa, paginação, `403` para Operador e para Gerente já desabilitado no provedor, `503` com o provedor fora e `Cache-Control: no-store`, em backend/core-api/src/test/java/br/com/fluxocaixa/core/api/UsuariosListaIT.java

### Implementação

- [X] T010 [P] Criar a migration com `senha_provisoria.id`, `senha_provisoria.usuario_id`, `senha_provisoria.empresa_id`, `senha_provisoria.motivo`, `senha_provisoria.gerada_por`, `senha_provisoria.gerada_em`, `senha_provisoria.expira_em`, `senha_provisoria.situacao` e `senha_provisoria.aviso_lido_em`, índices e permissões conforme a tabela `senha_provisoria` de data-model.md, em backend/core-api/src/main/resources/db/migration/V7__senha_provisoria.sql
- [X] T011 [P] Criar `PerfilAcesso` (`Usuário.Perfil` em data-model.md) em backend/core-api/src/main/java/br/com/fluxocaixa/core/domain/model/PerfilAcesso.java, e `Usuario`, com `Usuário.Identificador`, `Usuário.Empresa`, `Usuário.Situação` e `Usuário.Troca pendente` de data-model.md, em backend/core-api/src/main/java/br/com/fluxocaixa/core/application/dto/Usuario.java
- [X] T012 Criar a interface `ProvedorUsuarios` em backend/core-api/src/main/java/br/com/fluxocaixa/core/application/usecases/ProvedorUsuarios.java e as exceções `UsuarioDuplicadoException` e `ProvedorIndisponivelException` em backend/core-api/src/main/java/br/com/fluxocaixa/core/application/exceptions/
- [X] T013 [P] Criar `IdentidadeProperties` em backend/core-api/src/main/java/br/com/fluxocaixa/core/infrastructure/identidade/model/IdentidadeProperties.java e a configuração em backend/core-api/src/main/resources/application.yml; sem endereço, a gestão fica indisponível e o serviço sobe
- [X] T014 Implementar `KeycloakUsuarios` com `RestClient`, TLS pelo bundle `idp`, token de serviço reutilizado até vencer, limite de 2 s e duas operações simultâneas (U3, U7), em backend/core-api/src/main/java/br/com/fluxocaixa/core/infrastructure/identidade/KeycloakUsuarios.java
- [X] T015 Implementar `SenhaProvisoriaRepository` em backend/core-api/src/main/java/br/com/fluxocaixa/core/infrastructure/persistence/repositories/SenhaProvisoriaRepository.java
- [X] T016 [P] Acrescentar as ações de usuário de data-model.md, sem nome nem e-mail, em backend/core-api/src/main/java/br/com/fluxocaixa/core/infrastructure/audit/AuditoriaWriter.java
- [X] T017 Criar `AutorizacaoGestao`, que confere no provedor o autor ativo, Gerente e da mesma empresa, e trata alvo de outra empresa como inexistente (U3), em backend/core-api/src/main/java/br/com/fluxocaixa/core/application/usecases/AutorizacaoGestao.java
- [X] T018 Implementar `ListarUsuarios` em backend/core-api/src/main/java/br/com/fluxocaixa/core/application/usecases/ListarUsuarios.java, `UserResponse` e `UserPageResponse` em backend/core-api/src/main/java/br/com/fluxocaixa/core/api/dto/ e `GET /v1/users` com OpenAPI completo em backend/core-api/src/main/java/br/com/fluxocaixa/core/api/controllers/UserController.java
- [X] T019 Restringir `/v1/users/**` ao Gerente em backend/core-api/src/main/java/br/com/fluxocaixa/core/infrastructure/security/SecurityConfig.java e mapear `409` e `503` em RFC 7807 em backend/core-api/src/main/java/br/com/fluxocaixa/core/api/support/ProblemHandler.java
- [X] T020 Criar a área **Usuários**, só para o Gerente, com lista, carregamento, vazio, erro e nova tentativa, em frontend/src/features/usuarios/UsuariosPage.tsx e frontend/src/features/usuarios/api.ts, com rota e menu em frontend/src/app/App.tsx e testes em frontend/tests/unit/usuarios.test.tsx

**Checkpoint**: o Gerente vê os usuários da própria empresa; o registro de lançamentos funciona com o provedor parado.

---

## Phase 3: User Story 1 - Cadastrar um usuário (Priority: P1) 🎯 MVP

**Goal**: o Gerente cadastra Operadores e Gerentes, que entram com senha provisória e criam a própria.

**Independent Test**: cadastrar um Operador e um Gerente, entrar com cada um e conferir a empresa e as permissões.

### Tests for User Story 1

- [X] T021 [P] [US1] Testar o gerador: tamanho, política atendida, sem símbolos ambíguos e sem repetição, em backend/core-api/src/test/java/br/com/fluxocaixa/core/domain/GeradorDeSenhaTest.java
- [X] T022 [P] [US1] Testar `POST /v1/users` pelo contrato: criação dos dois perfis na empresa do autor, campo desconhecido e dados inválidos com `400`, duplicado com `409` e o campo, Operador com `403` e auditoria sem dados pessoais, em backend/core-api/src/test/java/br/com/fluxocaixa/core/api/UsuarioCadastroIT.java
- [X] T023 [P] [US1] Testar que a senha provisória exige troca no login, vence em 72 h, não vence se já trocada e é tratada uma só vez com duas instâncias, em backend/core-api/src/test/java/br/com/fluxocaixa/core/application/VencerSenhasIT.java
- [X] T024 [P] [US1] Testar o formulário, a confirmação para Gerente, nenhum perfil pré-selecionado, a senha exibida uma vez e a orientação após falha de rede, em frontend/tests/unit/usuarios-cadastro.test.tsx

### Implementation for User Story 1

- [X] T025 [P] [US1] Implementar `GeradorDeSenha` com `SecureRandom` (U9) em backend/core-api/src/main/java/br/com/fluxocaixa/core/domain/services/GeradorDeSenha.java
- [X] T026 [P] [US1] Criar `ComandoCadastro` e `SenhaGerada`, sem senha em `toString`, em backend/core-api/src/main/java/br/com/fluxocaixa/core/application/dto/, e `UserRequest` e `UserCreatedResponse`, com `Usuário.Nome de usuário`, `Usuário.Nome` e `Usuário.E-mail` validados conforme data-model.md, em backend/core-api/src/main/java/br/com/fluxocaixa/core/api/dto/
- [X] T027 [US1] Implementar `CadastrarUsuario`: auditoria do pedido, criação em uma chamada e registro da senha com `senha_provisoria.motivo` e `senha_provisoria.expira_em` de data-model.md, sem reter conexão do banco durante a chamada (U6, U7), em backend/core-api/src/main/java/br/com/fluxocaixa/core/application/usecases/CadastrarUsuario.java
- [X] T028 [US1] Adicionar `POST /v1/users` com OpenAPI completo em backend/core-api/src/main/java/br/com/fluxocaixa/core/api/controllers/UserController.java
- [X] T029 [US1] Implementar `VencerSenhasProvisorias`, com as transições de `senha_provisoria.situacao` de data-model.md e `SKIP LOCKED`, em backend/core-api/src/main/java/br/com/fluxocaixa/core/application/usecases/VencerSenhasProvisorias.java, e o agendamento em backend/core-api/src/main/java/br/com/fluxocaixa/core/infrastructure/AgendadorSenhas.java
- [X] T030 [US1] Criar frontend/src/features/usuarios/CadastroDialog.tsx e frontend/src/features/usuarios/SenhaProvisoriaDialog.tsx, mantendo a senha só na memória até fechar, e ligá-los a frontend/src/features/usuarios/UsuariosPage.tsx
- [X] T031 [US1] Testar cadastro, primeiro acesso com troca obrigatória e lançamento do novo usuário em frontend/tests/e2e/usuarios.spec.ts, e incluir a área e os diálogos em frontend/tests/e2e/acessibilidade.spec.ts

**Checkpoint**: a história 1 funciona sozinha e já pode ser demonstrada.

---

## Phase 4: User Story 2 - Desabilitar um usuário (Priority: P1)

**Goal**: o Gerente retira o acesso, com efeito em até 5 minutos.

**Independent Test**: desabilitar um usuário com sessão aberta, conferir que ele perde o acesso no prazo e que seus lançamentos continuam no histórico.

### Tests for User Story 2

- [X] T032 [P] [US2] Testar `POST /v1/users/{userId}/disable`: efeito, repetição, `404` para outra empresa, `409` para o próprio usuário, `403` para Operador e auditoria, em backend/core-api/src/test/java/br/com/fluxocaixa/core/api/UsuarioDesabilitarIT.java
- [X] T033 [P] [US2] Testar que dois Gerentes que se desabilitam ao mesmo tempo deixam sempre um ativo, repetindo a disputa, em backend/core-api/src/test/java/br/com/fluxocaixa/core/application/UltimoGerenteIT.java
- [X] T034 [P] [US2] Testar com relógio controlado que o token é recusado ao completar 300 s da emissão, em backend/core-api/src/test/java/br/com/fluxocaixa/core/api/PrazoDeAcessoIT.java e backend/reports-api/src/test/java/br/com/fluxocaixa/reports/api/PrazoDeAcessoIT.java
- [X] T035 [P] [US2] Testar a confirmação com o nome do usuário e a recusa explicada, em frontend/tests/unit/usuarios-situacao.test.tsx

### Implementation for User Story 2

- [X] T036 [US2] Implementar a desabilitação em backend/core-api/src/main/java/br/com/fluxocaixa/core/application/usecases/AlterarSituacaoUsuario.java: bloqueio por empresa no PostgreSQL, conferência de outro Gerente ativo, `enabled: false` e fim das sessões (U4, U8)
- [X] T037 [US2] Adicionar `POST /v1/users/{userId}/disable` com OpenAPI completo em backend/core-api/src/main/java/br/com/fluxocaixa/core/api/controllers/UserController.java
- [X] T038 [US2] Criar frontend/src/features/usuarios/ConfirmacaoDialog.tsx e a ação **Desabilitar** em frontend/src/features/usuarios/UsuariosPage.tsx, sem oferecê-la para o próprio usuário
- [X] T039 [US2] Testar com sessão aberta que a renovação é recusada e a tela volta à entrada, e que os lançamentos do usuário continuam no histórico, em frontend/tests/e2e/usuarios.spec.ts

**Checkpoint**: as histórias 1 e 2 cobrem o pedido original.

---

## Phase 5: User Story 3 - Consultar usuários e devolver o acesso (Priority: P2)

**Goal**: filtrar a lista, reabilitar e gerar nova senha provisória, com aviso ao usuário.

**Independent Test**: listar os usuários, comparar com os cadastrados, reabilitar um desabilitado e entrar com ele.

### Tests for User Story 3

- [X] T040 [P] [US3] Testar `enable` e o filtro `status`: mesmo perfil e senha, repetição, `404` para outra empresa e auditoria, em backend/core-api/src/test/java/br/com/fluxocaixa/core/api/UsuarioReabilitarIT.java
- [X] T041 [P] [US3] Testar `temporary-password`: senha anterior recusada, sessões encerradas, senha pendente substituída, `409` para desabilitado e para o próprio usuário, e `503` sem devolver senha se as sessões não encerrarem, em backend/core-api/src/test/java/br/com/fluxocaixa/core/api/SenhaProvisoriaIT.java
- [X] T042 [P] [US3] Testar o aviso: só para redefinição, só para o próprio usuário, ausente após confirmar e com repetição aceita, em backend/core-api/src/test/java/br/com/fluxocaixa/core/api/AvisoDeSenhaIT.java
- [X] T043 [P] [US3] Testar filtro, reabilitação, nova senha e aviso, inclusive com a consulta do aviso em falha, em frontend/tests/unit/usuarios-acesso.test.tsx

### Implementation for User Story 3

- [X] T044 [US3] Acrescentar a reabilitação em backend/core-api/src/main/java/br/com/fluxocaixa/core/application/usecases/AlterarSituacaoUsuario.java e o filtro por situação em backend/core-api/src/main/java/br/com/fluxocaixa/core/application/usecases/ListarUsuarios.java
- [X] T045 [US3] Implementar `GerarSenhaProvisoria` (U6, U9) em backend/core-api/src/main/java/br/com/fluxocaixa/core/application/usecases/GerarSenhaProvisoria.java e `TemporaryPasswordResponse` em backend/core-api/src/main/java/br/com/fluxocaixa/core/api/dto/TemporaryPasswordResponse.java
- [X] T046 [P] [US3] Implementar `AvisoDeSenha`, com `senha_provisoria.gerada_por`, `senha_provisoria.gerada_em` e `senha_provisoria.aviso_lido_em` de data-model.md, em backend/core-api/src/main/java/br/com/fluxocaixa/core/application/usecases/AvisoDeSenha.java, com `PasswordNoticeResponse` em backend/core-api/src/main/java/br/com/fluxocaixa/core/api/dto/ e as rotas de `/v1/me/password-notice`, liberadas aos dois perfis em SecurityConfig, em backend/core-api/src/main/java/br/com/fluxocaixa/core/api/controllers/PasswordNoticeController.java
- [X] T047 [US3] Adicionar `enable`, `temporary-password` e o filtro, com OpenAPI completo, em backend/core-api/src/main/java/br/com/fluxocaixa/core/api/controllers/UserController.java
- [X] T048 [US3] Adicionar filtro, **Reabilitar** e **Gerar nova senha** em frontend/src/features/usuarios/UsuariosPage.tsx, reutilizando os diálogos
- [X] T049 [P] [US3] Criar frontend/src/auth/AvisoSenhaRedefinida.tsx e exibi-lo após a entrada em frontend/src/app/App.tsx, sem bloquear o uso se a consulta falhar
- [X] T050 [US3] Testar o ciclo de nova senha, aviso e reabilitação em frontend/tests/e2e/usuarios.spec.ts e incluir os diálogos e o aviso em frontend/tests/e2e/acessibilidade.spec.ts

**Checkpoint**: todas as histórias funcionam de forma independente.

---

## Phase 6: Polish & Cross-Cutting Concerns

- [X] T051 [P] Configurar o endereço administrativo, o segredo e a liberação da core-api até o provedor em infra/k8s/base/core-api.yaml, infra/k8s/base/rede.yaml e infra/k8s/base/segredos.exemplo.yaml, com verificação em infra/scripts/test_k8s.py; sem criar nem alterar cluster
- [X] T052 [P] Fazer o mesmo no ECS em infra/ecs/manifestos/core-api/task-definition.json, infra/ecs/manifestos/keycloak/, infra/ecs/conteineres/rede.tf e infra/ecs/ambiente.env.example, sem expor a API administrativa no balanceador, com verificação em infra/scripts/test_ecs.py e infra/scripts/test_ecs_conteineres.py; sem aplicar na AWS
- [X] T053 Regenerar docs/openapi/core-api/swagger.yaml com `-Popenapi` e comparar com contracts/users-api.yaml
- [X] T054 [P] Acrescentar as sete operações a docs/postman/core-api.postman_collection.json
- [X] T055 [P] Acrescentar ao teste de isolamento o registro de lançamentos com o provedor lento e parado, em infra/scripts/teste-isolamento.sh
- [X] T056 [P] Conferir que senhas, nomes e e-mails não aparecem nos logs, em infra/scripts/verificar-logs.sh
- [X] T057 [P] Atualizar PRD.md, README.md, CLAUDE.md, infra/keycloak/README.md e docs/diagrams/data/, incluindo o novo prazo de acesso e o atalho `atualizar-realm.sh`
- [X] T058 Executar `mvn verify`, os testes do frontend e o roteiro de specs/006-gestao-usuarios/quickstart.md, e registrar os resultados em docs/validacao-gestao-usuarios.md

---

## Dependencies & Execution Order

### Phase Dependencies

```text
Phase 1 → Phase 2 → US1 → US2 → Phase 6
                      └──→ US3 ──┘
```

- **US1**: depende só da Phase 2.
- **US2**: depende só da Phase 2. Pode ser testada com os usuários de desenvolvimento, sem a US1.
- **US3**: usa `GeradorDeSenha`, `SenhaGerada` e `SenhaProvisoriaDialog` da US1, e `AlterarSituacaoUsuario` e `ConfirmacaoDialog` da US2.
- Dentro de cada história: testes, depois domínio e casos de uso, depois API, tela e teste no navegador.

### Conflitos entre histórias

US1, US2 e US3 alteram `UserController.java`, `UsuariosPage.tsx` e `usuarios.spec.ts`. Com mais de uma pessoa, integrar essas partes uma por vez.

### Parallel Opportunities

- **Phase 1**: T002 com T001.
- **Phase 2**: T007 com T008; depois T010, T011, T013 e T016.
- **US1**: T021 a T024 juntas; depois T025 com T026.
- **US2**: T032 a T035 juntas.
- **US3**: T040 a T043 juntas; T046 e T049 com as demais.
- **Phase 6**: T051, T052 e T054 a T057.

## Parallel Example: User Story 1

```text
T021 GeradorDeSenhaTest.java
T022 UsuarioCadastroIT.java
T023 VencerSenhasIT.java
T024 usuarios-cadastro.test.tsx
```

Os testes com contêineres podem ser escritos em paralelo, mas devem rodar em uma única execução: o Docker local tem cerca de 4 GB.

---

## Implementation Strategy

### MVP First

1. Phases 1 e 2. **Validar primeiro T006**, que confirma as hipóteses sobre o Keycloak; se alguma falhar, rever a decisão em research.md antes de seguir.
2. História 1, com validação e demonstração.

### Incremental Delivery

1. História 1: cadastro.
2. História 2: bloqueio. Aqui o pedido original está completo.
3. História 3: reabilitação e nova senha.
4. Implantação e documentação.

Não publicar a história 1 sem a 2: seria possível criar acessos sem poder retirá-los.

## Notes

- Uma tarefa só é marcada como concluída com os testes passando.
- `atualizar-realm.sh` altera o Keycloak local de quem usa o projeto: pedir confirmação antes de executá-lo em um volume existente.
- O Cognito não faz parte destas tarefas (U2).
