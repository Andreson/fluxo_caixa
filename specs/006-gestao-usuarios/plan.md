# Implementation Plan: Gestão de Usuários pelo Gerente

**Branch**: `006-gestao-usuarios` | **Date**: 2026-12-31 | **Spec**: [spec.md](./spec.md)

## Summary

O Gerente cadastra, lista, desabilita e reabilita usuários da própria empresa e gera senhas provisórias. A `core-api` recebe os pedidos, valida as regras e executa a mudança no provedor de identidade, que continua sendo a única fonte dos usuários. O PostgreSQL guarda só o controle das senhas provisórias e a auditoria. Decisões U1 a U10 em [research.md](./research.md).

## Technical Context

**Language/Version**: Java 25 (backend); TypeScript 7.1.2 (frontend)

**Primary Dependencies**: Spring Boot 4.2.1 e React, sem dependência nova; a API administrativa do Keycloak 26.8.4 é chamada com o `RestClient`

**Storage**: Keycloak (usuários) e PostgreSQL 17 (tabela `senha_provisoria` e `log_auditoria`)

**Testing**: JUnit 5, Testcontainers com PostgreSQL e Keycloak reais, Vitest e Playwright

**Target Platform**: Docker Compose, Kubernetes e ECS Fargate

**Project Type**: aplicação web (API e frontend)

**Performance Goals**: cadastro em até 1 minuto de uso (SC-001); bloqueio efetivo em até 5 minutos (SC-003)

**Constraints**: o registro de lançamentos não pode depender desta área (FR-016); chamadas ao provedor com limite de 2 s e no máximo duas operações de gestão simultâneas por instância

**Scale/Scope**: 10 a 100 empresas com poucos usuários cada; uma tela nova, sete operações na API

## Constitution Check

*Verificado antes da Phase 0 e de novo após a Phase 1, contra a constituição 2.3.0.*

| Princípio | Situação | Como é atendido |
| :--- | :---: | :--- |
| I. Imutabilidade | Passa | Nada muda em `lancamento_caixa`; desabilitar preserva o autor (FR-010) |
| II. Registro disponível | Passa | Limites de tempo e de concorrência próprios; o registro não chama o provedor (U7) |
| III. Segregação | Passa | Só PostgreSQL e provedor de identidade; nada vai ao MongoDB |
| IV. Idempotência | Passa | Vale para lançamentos. Aqui, o nome de usuário único impede duplicar o cadastro (U6) |
| V. Testes | Passa | Keycloak e PostgreSQL reais em contêineres; cobertura mínima de 80% |
| VI. Acesso mínimo | Passa | Regra de empresa e perfil no servidor; credencial própria, restrita ao realm (U3) |
| VII. Contratos e operação | Passa | OpenAPI regenerado, erros RFC 7807 e auditoria |

Nenhuma violação. **Risco registrado:** a credencial de gestão alcança usuários de todas as empresas, porque o Keycloak não limita por atributo. O isolamento fica na `core-api` e tem testes dedicados (U3).

## Project Structure

### Documentation (this feature)

```text
specs/006-gestao-usuarios/
├── spec.md
├── plan.md
├── research.md
├── data-model.md
├── contracts/users-api.yaml
├── quickstart.md
└── tasks.md        # criado por /speckit-tasks
```

### Source Code (repository root)

```text
backend/core-api/src/main/java/br/com/fluxocaixa/core/
├── api/
│   ├── controllers/{UserController,PasswordNoticeController}.java
│   └── dto/{UserRequest,UserResponse,UserPageResponse,UserCreatedResponse,TemporaryPasswordResponse,PasswordNoticeResponse}.java
├── application/
│   ├── dto/{ComandoCadastro,Usuario,SenhaGerada}.java
│   ├── exceptions/{UsuarioDuplicadoException,ProvedorIndisponivelException}.java
│   └── usecases/{CadastrarUsuario,AlterarSituacaoUsuario,GerarSenhaProvisoria,ListarUsuarios,VencerSenhasProvisorias,AvisoDeSenha,ProvedorUsuarios}.java
├── domain/
│   ├── model/PerfilAcesso.java
│   └── services/GeradorDeSenha.java
└── infrastructure/
    ├── identidade/{KeycloakUsuarios.java,model/IdentidadeProperties.java}
    ├── persistence/repositories/SenhaProvisoriaRepository.java
    └── AgendadorSenhas.java
backend/core-api/src/main/resources/db/migration/V7__senha_provisoria.sql
frontend/src/features/usuarios/{UsuariosPage,CadastroDialog,SenhaProvisoriaDialog,ConfirmacaoDialog,api}.tsx|ts
frontend/src/auth/AvisoSenhaRedefinida.tsx
infra/keycloak/realm-fluxo-caixa.json          # grupos, cliente de gestão, prazo e política de senha
infra/scripts/atualizar-realm.sh               # aplica o mesmo a um volume existente
infra/{docker-compose.yml,k8s,ecs}             # endereço administrativo, segredo e liberação de rede
```

**Structure Decision**: a gestão fica na `core-api`, sem serviço novo: ela já recebe as escritas, é exposta e grava a auditoria. `ProvedorUsuarios` é uma interface, para o Cognito entrar depois sem mudar regras nem telas (U2).

## Configuração nova

| Variável | Uso |
| :--- | :--- |
| `IDP_ADMIN_URL` | Endereço interno da API administrativa; nunca exposto no Ingress nem no ALB |
| `IDP_GESTAO_CLIENTE` | Cliente de serviço, padrão `fluxo-caixa-gestao` |
| `IDP_GESTAO_SEGREDO` | Segredo do cliente, fora do Git |

Sem `IDP_ADMIN_URL`, a gestão responde `503` e o restante da `core-api` funciona.

## Ordem de implementação

1. **Base:** realm, `atualizar-realm.sh`, migration e `KeycloakUsuarios`, com testes contra o Keycloak real.
2. **História 1:** cadastro com senha provisória e troca obrigatória.
3. **História 2:** desabilitar, com o prazo de 5 minutos nas duas APIs.
4. **História 3:** listar, reabilitar, redefinir senha e avisar o usuário.
5. **Implantação:** Compose, Kubernetes, ECS e documentação.

## Dependências e riscos

- **Cognito:** há um trabalho em andamento em `infra/cognito`. Este plano entrega o Keycloak, usado no ambiente local e na homologação. Se o Cognito for adotado, falta uma segunda implementação de `ProvedorUsuarios` (U2).
- **Spec 004:** usa a mesma lista de usuários e a mesma integração. Implementar esta antes evita trabalho duplicado.
- **Spec 005:** também pode precisar de migration. A que entrar depois usa o próximo número.
- **Acesso mais curto:** com o provedor fora do ar, quem está no sistema passa a ter até 5 minutos de uso, e não 15 (U4).
