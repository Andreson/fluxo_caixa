---
name: brainstorm-egm-speckit
description: >-
  Sabatina e enriquece ideias de software combinando o brainstorm multi-lente
  do Elephant-Goldfish Model (EGM) com o formato do /speckit-specify do GitHub
  Spec Kit. Identifica lacunas, inconsistências, casos de borda e incrementos
  criativos antes de gerar `specs/NNN-feature/spec.md` e
  `checklists/requirements.md` prontos para `/speckit-plan`. Use quando o
  usuário pedir para sabatinar uma ideia, fazer brainstorm SDD, especificar uma
  feature ou produzir artefatos compatíveis com speckit-specify e speckit-plan.
argument-hint: "Descreva a ideia ou feature que você quer sabatinar e especificar"
user-invocable: true
disable-model-invocation: false
---

# SpecKit EGM Brainstorm

Motor de sabatina e especificação que une a crítica em contexto limpo do
Elephant-Goldfish Model (EGM) à estrutura executável do `/speckit-specify`.
Transforma uma ideia incompleta em `spec.md` sem ambiguidades, livre de decisões
de implementação e pronto para `/speckit-plan`.

## Entrada do usuário

```text
$ARGUMENTS
```

Trate o texto acima como a ideia inicial. Se estiver vazio, peça a ideia em uma
frase e pare; não invente escopo.

## Quando usar

- O usuário quer que a ideia seja sabatinada antes de virar código.
- O usuário quer descobrir lacunas, contradições e casos de borda no planejamento.
- O usuário quer sugestões criativas sem inflar o MVP.
- O usuário quer sair do brainstorm com `spec.md` e `checklists/requirements.md`
  prontos para `/speckit-plan`.

## Princípios

- **O QUE e POR QUE, nunca o COMO.** A spec descreve comportamento, personas,
  regras de negócio e critérios de sucesso. Stack, framework, banco, schema e
  endpoint pertencem ao `/speckit-plan`.
- **Zero bajulação (EGM).** Não concorde por padrão. Ataque premissas frágeis,
  fluxos sem saída e contradições primeiro. Sem "excelente", "brilhante" ou "perfeito".
- **Incerteza explícita.** Não adivinhe o que o usuário não disse. Resolva na
  sabatina; se o usuário optar por deixar aberto, registre
  `[NEEDS CLARIFICATION: pergunta específica]` — no máximo 3 marcadores,
  priorizando escopo > segurança/privacidade > UX (mesmo limite do
  `/speckit-specify` do repositório).
- **Criatividade controlada.** Incrementos criativos entram separados do escopo,
  como propostas opcionais com valor, custo e risco — nunca como requisito silencioso.
- **Artefato primeiro.** Não despeje a spec no chat. Grave os arquivos e use o
  chat para sabatina, decisões e resumo de lacunas.
- **pt-BR** em todo artefato, com termos técnicos consagrados em inglês.

## Delegação Elephant → Goldfish (Claude Code)

- **Elephant (esta sessão):** lê o contexto, conduz a sabatina com o usuário,
  consolida respostas e escreve os artefatos.
- **Goldfish (subagentes via ferramenta `Task`):** uma chamada por lente, todas
  no mesmo turno para rodar em paralelo, com `subagent_type: general-purpose`.
  O prompt leva **somente** a hipótese ancorada, os trechos relevantes da
  Constituição e o papel da lente — nunca o histórico da conversa.
- **Contrato de saída do Goldfish:** somente leitura, sem editar arquivos:
  `ACHADOS` (até 5, com gravidade Alta/Média/Baixa e a premissa afetada),
  `PERGUNTAS` (só as que bloqueiam) e `INCREMENTOS` (quando a lente for criativa).
- **Fallback:** se `Task` não estiver disponível ou o custo não compensar, rode
  as mesmas 6 lentes inline, nesta sessão, com postura cética e separando os
  achados por lente.

Modelo de prompt:

```text
Você é o revisor <LENTE> de uma sabatina SDD. Não edite arquivos.
Ideia ancorada: <2–3 frases>
Constituição/contexto: <trechos aplicáveis>
Ataque a proposta por esta lente: <descrição da lente>.
Devolva ACHADOS com gravidade e a premissa afetada; PERGUNTAS que bloqueiam;
INCREMENTOS se a lente for a criativa. Não elogie e não proponha stack.
```

## As 6 lentes Goldfish

1. **Caçador de lacunas (Requirements Auditor):** o que foi assumido como óbvio
   e não explicado? (autenticação, permissões, estados vazios, limites,
   notificações, exclusão de dados).
2. **Detector de inconsistências (Logic & State Critic):** regras que se
   contradizem, fluxos sem saída, estados órfãos entre personas e jornadas.
3. **Advogado de casos de borda (Edge-Case Challenger):** falha de rede,
   concorrência, dados inválidos, cancelamento no meio do fluxo, uso malicioso.
4. **Guardião da abstração SDD (Spec-Kit Purist):** vazou decisão de tecnologia?
   Os requisitos são testáveis e mensuráveis?
5. **Catalisador criativo (TRIZ / Product Innovator):** como eliminar
   trade-offs aparentes e quais incrementos simples multiplicam o valor?
6. **Fiscal de escopo e MVP (YAGNI Enforcer):** o que precisa ficar
   explicitamente fora agora para não inflar a entrega?

## Fluxo

### Passo 1 — Contexto e sabatina inicial

1. **Leia o contexto mínimo:**
   - `.specify/memory/constitution-summary.md` (sempre); `constitution.md`
     completo só se a ideia tocar um princípio ambíguo.
   - `.specify/feature.json`, `specs/` e `specs/README.md` (numeração e nomes).
   - `docs/progresso-sdd.md` (estado atual; evite duplicar feature existente).
   - `contracts/` apenas em leitura, se a ideia tocar contrato existente.
   - Não abra PDFs, `.docx`, backups, `coverage.out` nem `node_modules`.
2. **Pergunte em uma rodada, sem menus de múltipla escolha:** personas e dor
   real; fluxo ponta a ponta (gatilho → resultado); regras implícitas
   (permissão, limite, falha, privacidade, ciclo de vida); o que está fora de
   escopo. No máximo 5 perguntas curtas e específicas.
3. **Portão de prontidão:** resuma a hipótese ancorada em 2–3 frases e peça
   confirmação explícita para rodar as lentes e gerar a primeira versão. Sem
   confirmação, não gere arquivo.

### Passo 2 — Sabatina Goldfish e incrementos

1. Dispare as 6 lentes em paralelo e consolide.
2. Apresente no chat, de forma objetiva:
   - **Lacunas e contradições** (com gravidade e o que afetam).
   - **Perguntas de clarificação** que ainda bloqueiam a spec.
   - **2–4 incrementos criativos** com valor, custo e risco.
3. Peça decisão sobre cada incremento (aprovar, adaptar ou descartar). Use
   `AskUserQuestion` apenas aqui e no Passo 3, quando houver 2–4 opções discretas.

### Passo 3 — Refinamento

Incorpore as respostas. Se uma decisão criar nova lacuna ou contradição,
sinalize antes de consolidar. Repita até não restar ambiguidade bloqueante.

### Passo 4 — Artefatos compatíveis com `/speckit-specify`

1. **Diretório e numeração (não crie branch):**
   - Respeite `.specify/init-options.json` → `feature_numbering: sequential`.
   - Rode
     `.specify/scripts/bash/create-new-feature.sh --json --short-name "<slug-2-a-4-palavras>" "<descrição>"`.
     O script cria `specs/NNN-slug/spec.md` a partir do template resolvido,
     atualiza `.specify/feature.json` e devolve `BRANCH_NAME`, `SPEC_FILE` e
     `FEATURE_NUM`; ele **não** cria branch. Execute com `bash` ou direto pelo
     shebang — `sh` no macOS quebra o script.
   - Se o script falhar, pare e reporte; não monte o diretório à mão.
2. **Preencha `spec.md` preservando a ordem e os títulos do template:**
   - **Metadados:** `Feature Branch` (`NNN-slug`), `Created` (`YYYY-MM-DD`),
     `Status` (`Ready for Plan` sem marcadores; `Draft` com marcadores), `Input`
     (resumo da ideia original).
   - **`## Overview`** (opcional, recomendado): problema, objetivo e valor.
   - **`## User Scenarios & Testing`:** histórias priorizadas (`P1`, `P2`,
     `P3`), cada uma com `Why this priority`, `Independent Test` e
     `Acceptance Scenarios` em `Given / When / Then`; seção `### Edge Cases`.
   - **`## Requirements`:** `### Functional Requirements` (`FR-001`...),
     `### Non-Functional Requirements` (`NFR-001`..., mensuráveis) e
     `### Key Entities` em linguagem de negócio (sem DDL).
   - **`## Success Criteria` → `### Measurable Outcomes`** (`SC-001`...,
     verificáveis sem detalhe de implementação).
   - **`## Assumptions & Out-of-Scope`:** premissas, incrementos aprovados vs.
     descartados e o que não será construído agora.
3. **Gere `checklists/requirements.md`** com os blocos do `/speckit-specify`
   (`Content Quality`, `Requirement Completeness`, `Feature Readiness`) e, no
   harness, mais um bloco `## Constituição (Fluxo de Caixa Diário)`:
   - Sem PII, token ou segredo em exemplos e requisitos.
   - Nenhum princípio da Constituição violado.
   - Escopo do MVP declarado e incrementos fora dele registrados.
4. **Valide antes do handoff:**
   - `grep -n "NEEDS CLARIFICATION"` no `spec.md` (mais de 3 → volte ao Passo 3).
   - Procure termos de stack (`Java`, `Spring`, `Postgres`, `MongoDB`,
     `RabbitMQ`, `Redis`, `Kubernetes`, `outbox`, `endpoint`, `schema`) e remova ou justifique cada
     ocorrência.
   - Confirme que todo `FR` é testável, todo `SC` é mensurável e o `Status`
     corresponde aos marcadores.
   - Se você puder editar arquivos compartilhados (confira `git status`),
     acrescente a linha da nova spec em `docs/progresso-sdd.md` (0 tarefas,
     `Draft`) e **uma linha no topo** de `docs/progresso/AAAA-MM.md`. Caso
     outro agente esteja editando esses arquivos, avise o usuário em vez de
     disputar o arquivo.
5. **Handoff:** informe os caminhos criados. Sem marcadores → `/speckit-plan`.
   Com marcadores → `/speckit-clarify` e depois `/speckit-plan`. Deixe claro que
   `plan.md`, `data-model.md`, `contracts/` e `tasks.md` **não** são gerados aqui.

## Não faça

- Não crie branch, commit nem push.
- Não escreva `plan.md`, `tasks.md`, `data-model.md` ou contratos.
- Não altere `contracts/`, `AGENTS.md`, `CLAUDE.md`, a Constituição nem código.
- Não copie a saída bruta dos subagentes para o chat ou para a spec.
- Não use adjetivos vazios nem invente detalhes ausentes.
