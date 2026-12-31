# Feature Specification: Gestão de Usuários pelo Gerente

**Feature Branch**: `006-gestao-usuarios`

**Created**: 2026-12-31

**Status**: Ready for Plan

**Input**: User description: "Crie uma feature para o usuário do tipo gerente poder cadastrar novos usuários. Apenas o usuário do tipo gerente pode criar novos usuários. Ele pode criar usuários do tipo gerente e do tipo operador. Crie também uma funcionalidade para que o gerente possa desabilitar o usuário."

## Overview

**Problema:** hoje só quem administra o provedor de identidade cria ou bloqueia usuários. A empresa depende do suporte para dar acesso a um funcionário novo e, pior, para tirar o de quem saiu.

**Objetivo:** permitir que o Gerente cadastre usuários da própria empresa, como Operador ou Gerente, e desabilite quem não deve mais entrar.

**Usuários:** Gerente. O Operador não vê nem usa esta área.

**Termos:**

- **Perfil de acesso:** Operador ou Gerente, os dois já existentes. Define as permissões.
- **Desabilitar:** impedir o acesso sem apagar o usuário nem o histórico dele.

## Clarifications

### Session 2026-12-31

- Q: Como o novo usuário deve receber a primeira senha para entrar no sistema? → A: Senha provisória gerada pelo sistema, mostrada uma única vez ao Gerente, com troca obrigatória no primeiro acesso.
- Q: Em quanto tempo um usuário desabilitado que já está com o sistema aberto deve perder o acesso? → A: Em até 5 minutos.
- Q: O Gerente deve poder gerar uma nova senha provisória para um usuário que já usa o sistema e esqueceu a senha? → A: Sim, para Operadores e Gerentes da empresa, encerrando as sessões abertas, com registro de quem gerou e aviso ao usuário no próximo acesso.

## User Scenarios & Testing *(mandatory)*

### User Story 1 - Cadastrar um usuário (Priority: P1)

O Gerente cadastra um funcionário como Operador ou Gerente, e ele passa a acessar os dados da mesma empresa.

**Why this priority**: é o pedido central e elimina a dependência do suporte.

**Independent Test**: cadastrar um Operador e um Gerente, entrar com cada um e conferir a empresa e as permissões.

**Acceptance Scenarios**:

1. **Given** um Gerente na área de usuários, **When** informa dados válidos e o perfil Operador, **Then** o usuário é criado na mesma empresa e tem só as permissões de Operador.
2. **Given** um Gerente na área de usuários, **When** escolhe o perfil Gerente, **Then** vê o aviso de que esse usuário também poderá cadastrar e desabilitar outros, confirma, e o usuário é criado.
3. **Given** um nome de usuário ou e-mail já em uso, **When** o Gerente tenta cadastrar, **Then** nada é criado e a mensagem indica o campo, sem revelar a empresa de quem o usa.
4. **Given** um usuário recém-criado, **When** entra com a senha provisória, **Then** precisa criar uma senha própria antes de usar o sistema, e a provisória deixa de valer.
5. **Given** um Operador, **When** tenta cadastrar por qualquer meio, inclusive fora da tela, **Then** o pedido é recusado e nada é criado.

---

### User Story 2 - Desabilitar um usuário (Priority: P1)

O Gerente retira o acesso de quem saiu da empresa ou não deve mais usar o sistema.

**Why this priority**: acesso ativo de quem saiu é risco direto aos dados financeiros.

**Independent Test**: desabilitar um usuário com sessão aberta, conferir que ele perde o acesso no prazo e que seus lançamentos continuam no histórico.

**Acceptance Scenarios**:

1. **Given** um usuário ativo da mesma empresa, **When** o Gerente o desabilita e confirma, **Then** ele não consegue mais entrar e aparece como desabilitado.
2. **Given** um usuário desabilitado com sessão aberta, **When** passam 5 minutos, **Then** nenhuma operação dele é aceita.
3. **Given** um usuário desabilitado, **When** o histórico é consultado, **Then** seus lançamentos continuam iguais, com o nome dele.
4. **Given** um Gerente, **When** tenta desabilitar a si mesmo, **Then** o pedido é recusado com o motivo.

---

### User Story 3 - Consultar usuários e devolver o acesso (Priority: P2)

O Gerente vê quem tem acesso à empresa e devolve o acesso a quem foi desabilitado por engano ou esqueceu a senha.

**Why this priority**: dá visão de quem tem acesso e permite corrigir um engano, mas cadastro e bloqueio já entregam valor.

**Independent Test**: listar os usuários, comparar com os cadastrados, reabilitar um desabilitado e entrar com ele.

**Acceptance Scenarios**:

1. **Given** um Gerente, **When** abre a área de usuários, **Then** vê só os da própria empresa, com nome, nome de usuário, e-mail, perfil e situação.
2. **Given** um usuário desabilitado, **When** o Gerente o reabilita, **Then** ele volta a entrar com o mesmo perfil.
3. **Given** um usuário que esqueceu a senha, **When** o Gerente confirma a geração de uma nova, **Then** vê a senha provisória uma única vez, a anterior deixa de valer e o usuário é avisado ao entrar.
4. **Given** um Gerente de outra empresa, **When** tenta ver, desabilitar, reabilitar ou redefinir a senha do usuário, **Then** o pedido é recusado sem revelar se ele existe.

### Edge Cases

- **Dois Gerentes se desabilitam ao mesmo tempo:** a empresa nunca fica sem Gerente ativo; um dos pedidos é recusado.
- **Pedido repetido por falha de rede:** não cria usuário duplicado, e desabilitar quem já está desabilitado não é erro.
- **Senha provisória perdida ou vencida:** o Gerente gera outra; a perdida não pode ser consultada.
- **Falha no meio do cadastro:** nenhum usuário fica criado sem empresa ou sem perfil.
- **Provedor de identidade fora do ar:** a gestão de usuários informa a indisponibilidade; quem já está no sistema continua registrando lançamentos até o acesso atual vencer, em até 5 minutos.
- **Gerente desabilitado durante um cadastro:** o pedido é recusado assim que ele perde o acesso.

## Requirements *(mandatory)*

### Functional Requirements

**Cadastro**

- **FR-001**: Somente o Gerente DEVE poder cadastrar usuários, com os perfis Operador ou Gerente.
- **FR-002**: O usuário criado DEVE pertencer à empresa do Gerente que o cadastrou. A empresa NÃO DEVE ser escolhida nem aceita no pedido.
- **FR-003**: O cadastro DEVE exigir nome (2 a 100 caracteres), nome de usuário (3 a 50 letras minúsculas, números, ponto, hífen ou sublinhado), e-mail válido e perfil. Nenhum perfil DEVE vir selecionado.
- **FR-004**: Nome de usuário e e-mail DEVEM ser únicos em todo o sistema.
- **FR-005**: Criar um Gerente DEVE exigir confirmação, com aviso do que ele poderá fazer.
- **FR-006**: O sistema DEVE gerar uma senha provisória aleatória, mostrá-la uma única vez ao Gerente e exigir a troca no primeiro acesso, antes de qualquer outra operação.
- **FR-018**: A senha provisória DEVE deixar de valer após a troca ou em 72 horas, o que ocorrer primeiro.
- **FR-019**: O Gerente DEVE poder gerar nova senha provisória, com as regras das FR-006 e FR-018, para qualquer outro usuário ativo da própria empresa, tenha ele feito o primeiro acesso ou não. A senha anterior DEVE deixar de valer na hora, e as sessões abertas DEVEM perder o acesso em até 5 minutos.
- **FR-020**: No acesso seguinte, o usuário DEVE ser avisado de que a senha foi redefinida, por quem e quando.

**Desabilitar e reabilitar**

- **FR-007**: Somente o Gerente DEVE poder desabilitar e reabilitar usuários, e só os da própria empresa, sejam Operadores ou Gerentes.
- **FR-008**: O usuário desabilitado NÃO DEVE conseguir entrar, e suas sessões abertas DEVEM perder o acesso em até 5 minutos. O registro de lançamentos NÃO DEVE passar a depender de uma consulta à situação do usuário a cada operação.
- **FR-009**: O Gerente NÃO DEVE poder desabilitar a si mesmo, e toda empresa DEVE manter ao menos um Gerente ativo.
- **FR-010**: Desabilitar NÃO DEVE apagar o usuário nem alterar lançamentos, estornos ou registros feitos por ele.
- **FR-011**: Desabilitar DEVE exigir confirmação com o nome do usuário.

**Consulta**

- **FR-012**: O Gerente DEVE ver a lista dos usuários da própria empresa, com nome, nome de usuário, e-mail, perfil e situação, e poder filtrar por situação.

**Segurança e operação**

- **FR-013**: Toda permissão DEVE ser validada no servidor, e não só escondida na tela.
- **FR-014**: Todo cadastro, desabilitação, reabilitação, geração de senha provisória e tentativa negada DEVE registrar autor, usuário afetado, ação e horário.
- **FR-015**: Senhas e dados pessoais NÃO DEVEM aparecer em registros de operação.
- **FR-016**: Uma falha nesta área NÃO DEVE impedir o registro de lançamentos nem as consultas.
- **FR-017**: As telas DEVEM atender aos requisitos NFR-011 e NFR-012 da spec 001: uso completo a partir de 360 px, só com o teclado e WCAG 2.2 nível AA.

### Key Entities

- **Usuário**: nome, nome de usuário, e-mail, empresa, perfil de acesso e situação. Pertence a uma única empresa.
- **Situação do usuário**: ativo ou desabilitado. A mudança é reversível.
- **Registro de gestão**: autor, usuário afetado, ação e horário.

## Success Criteria *(mandatory)*

### Measurable Outcomes

- **SC-001**: O Gerente cadastra um usuário em até 1 minuto, sem ajuda do suporte.
- **SC-002**: 100% das tentativas de cadastro ou bloqueio por Operador, ou sobre outra empresa, são recusadas sem mudar nada.
- **SC-003**: 100% dos usuários desabilitados perdem o acesso em até 5 minutos, inclusive com sessão aberta.
- **SC-004**: Nenhuma empresa fica sem Gerente ativo, mesmo com pedidos simultâneos.
- **SC-005**: Os lançamentos e saldos são idênticos antes e depois de desabilitar seu autor.
- **SC-006**: As telas novas passam na verificação automática de acessibilidade em 360 e 1280 px.

## Assumptions

- Usuários, senhas e autenticação continuam no provedor de identidade atual.
- Reabilitar não foi pedido, mas está incluído: sem isso, um engano só se corrige pelo suporte.
- Hoje o acesso vale por até 15 minutos sem renovação; cumprir a FR-008 exige reduzir esse tempo para no máximo 5 minutos.
- O prazo de 72 horas da senha provisória é um valor adotado aqui. O Gerente a entrega por um meio próprio, fora do sistema.
- **Risco aceito:** o Gerente que gera a senha provisória poderia usá-la antes do usuário. O registro e o aviso da FR-020 tornam isso visível, mas não o impedem.
- O primeiro Gerente de cada empresa continua sendo criado fora desta funcionalidade.
- A edição de nome, e-mail e perfil pertence à spec 004.
- **Fora do escopo:** envio de e-mail, recuperação de senha pelo próprio usuário, excluir usuários, cadastrar empresas, criar perfis de acesso e importar usuários em lote.
