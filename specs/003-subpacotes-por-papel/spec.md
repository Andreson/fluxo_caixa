# Feature Specification: Subpacotes por Papel da Classe

**Feature Branch**: `003-subpacotes-por-papel`

**Created**: 2026-12-31

**Status**: Ready for Plan

**Input**: User description: "crie uma regra ou um hook para sempre criar subpackages na app para separar classes de DTO, VO, record, em pacotes separados de classes de lógica. Ex.: no pacote core/api, criar os subpackages controllers e dto para as classes de request e response. Use a mesma lógica em todos os pacotes da aplicação; o pacote de persistence separe em dois subpackages, um para repositories e outro para entities."

## Overview

**Problema:** nos serviços Java, classes que só carregam dados ficam no mesmo pacote das que executam lógica. Em `core/api`, por exemplo, há 13 classes juntas: controllers, dados de entrada e saída e tratamento de erros.

**Objetivo:** separar os dois tipos em todo o código existente e impedir, de forma automática, que voltem a se misturar.

**Usuários:** quem desenvolve ou revisa o código, inclusive o Claude Code. Nada muda para Operador e Gerente.

**Termos:**

- **Classe de dados:** carrega valores e não coordena trabalho. Inclui DTO, VO, `record`, `enum`, entidade persistida e propriedades de configuração. Um `record` de domínio continua sendo classe de dados mesmo quando valida ou calcula os próprios valores.
- **Classe de lógica:** coordena trabalho ou acessa recursos. Inclui controller, caso de uso, repositório, componente, configuração e utilitário.

## User Scenarios & Testing *(mandatory)*

### User Story 1 - Bloquear mistura em código novo (Priority: P1)

Quem cria ou altera uma classe no pacote errado é avisado na hora, com o motivo e o pacote correto.

**Why this priority**: é o pedido central. Sem a verificação automática, a organização se perde com o tempo.

**Independent Test**: tentar criar classes em pacotes certos e errados e conferir o que é aceito ou recusado.

**Acceptance Scenarios**:

1. **Given** o pacote `api`, **When** o Claude Code tenta criar nele um `record` de requisição, **Then** a gravação é recusada e a mensagem indica `api/dto`.
2. **Given** o pacote `api/dto`, **When** se tenta criar nele um controller, **Then** a gravação é recusada e a mensagem indica `api/controllers`.
3. **Given** o pacote `infrastructure/persistence`, **When** se tenta criar nele uma entidade ou um repositório, **Then** a gravação é recusada e a mensagem indica `entities` ou `repositories`.
4. **Given** uma classe no pacote correto, **When** é criada ou alterada, **Then** a gravação segue sem aviso.
5. **Given** uma classe misturada por outro meio, como terminal ou IDE, **When** o Claude Code encerra o trabalho, **Then** ela aparece nas pendências com o destino correto.

---

### User Story 2 - Reorganizar o código existente (Priority: P1)

Todas as classes atuais passam para o subpacote do seu papel, sem mudar o que o sistema faz.

**Why this priority**: a regra só pode valer para tudo se o código atual já a cumprir.

**Independent Test**: comparar testes e contratos das APIs antes e depois da mudança.

**Acceptance Scenarios**:

1. **Given** os cinco módulos Java, **When** a reorganização termina, **Then** a verificação não aponta nenhuma classe fora do lugar.
2. **Given** os testes existentes, **When** são executados depois da mudança, **Then** todos passam, sem remoção de testes nem alteração do que verificam.
3. **Given** os contratos publicados das duas APIs, **When** são gerados de novo, **Then** ficam idênticos aos anteriores.

---

### User Story 3 - Consultar a regra (Priority: P2)

Quem começa a trabalhar no projeto descobre onde colocar cada classe sem precisar errar antes.

**Why this priority**: evita bloqueios desnecessários, mas a verificação funciona sem isso.

**Independent Test**: escolher uma classe qualquer e achar o destino só pela documentação.

**Acceptance Scenarios**:

1. **Given** a documentação do projeto, **When** alguém vai criar uma classe, **Then** encontra ali o subpacote do papel dela.
2. **Given** uma mensagem de bloqueio, **When** é comparada à documentação, **Then** as duas indicam o mesmo destino.

### Edge Cases

- **Dados declarados dentro de uma classe de lógica:** se forem usados fora dela, viram classe própria no subpacote de dados; se forem privados, podem ficar.
- **Dados declarados dentro de outra classe de dados:** permitidos, como os itens de uma resposta.
- **Pacote com um só papel:** usa o subpacote mesmo assim, para o destino não depender dos vizinhos. A exceção é a lógica técnica de `infrastructure` (FR-003).
- **Subdivisão por assunto:** permitida dentro do subpacote, como `api/dto/relatorios`.
- **Classe principal do serviço:** continua na raiz do módulo, de onde os componentes são localizados.
- **Exceções:** não são dados nem lógica; ficam em `exceptions`.
- **Alteração parcial de um arquivo:** o papel é decidido pelo conteúdo completo, não só pelo trecho alterado.
- **Palavras como `record` ou `class` em comentário ou texto:** não influenciam a classificação.
- **Classe cujo papel não é reconhecido:** não é bloqueada na gravação, mas aparece na revisão ao encerrar.
- **Falha da própria verificação:** é informada e não impede o trabalho, como nas regras atuais.

## Requirements *(mandatory)*

### Functional Requirements

**Organização**

- **FR-001**: Um pacote NÃO DEVE conter, ao mesmo tempo, classes de dados e classes de lógica.
- **FR-002**: Cada classe DEVE ficar no subpacote do seu papel:

| Pacote | Subpacote | Conteúdo |
| :--- | :--- | :--- |
| `api` | `controllers` | Controllers |
| `api` | `dto` | Dados de requisição e resposta |
| `api` | `support` | Tratamento de erros e utilitários da API |
| `application` | `usecases` | Casos de uso e os contratos e componentes que os apoiam |
| `application` | `dto` | Comandos, resultados e demais dados trocados com os casos de uso |
| `domain` | `model` | Objetos de valor e enumerações do domínio |
| `domain` | `services` | Lógica de domínio que não pertence a um objeto de valor |
| Qualquer um | `exceptions` | Exceções |
| Acesso a dados (`persistence` e `mongo`) | `repositories` | Repositórios |
| Acesso a dados (`persistence` e `mongo`) | `entities` | Entidades persistidas e dados lidos do banco |
| Acesso a dados (`persistence` e `mongo`) | `config` | Configuração e apoio à conexão, índices e transações |
| Demais pacotes de `infrastructure` | `model` | Classes de dados, inclusive propriedades de configuração |

- **FR-003**: Nos demais pacotes de `infrastructure`, as classes de lógica PODEM continuar no pacote técnico em que estão, como `security` ou `cdc`.
- **FR-004**: Dados declarados dentro de uma classe de lógica e usados fora dela DEVEM virar classe própria no subpacote de dados.
- **FR-005**: A regra DEVE valer para todos os módulos Java, atuais e futuros. Um pacote só com dados, como o dos contratos de eventos, já está conforme.

**Verificação**

- **FR-006**: A criação ou alteração de classe pelo Claude Code fora do subpacote correto DEVE ser recusada antes da gravação.
- **FR-007**: Ao encerrar o trabalho, todas as classes DEVEM ser verificadas, inclusive as alteradas por outros meios.
- **FR-008**: Toda recusa ou pendência DEVE informar o arquivo, o motivo e o subpacote de destino.
- **FR-009**: As proteções automáticas que já existem DEVEM continuar funcionando após a mudança de pacotes, inclusive a que cobra a atualização dos contratos das APIs.
- **FR-010**: A verificação DEVE ter testes automatizados com casos aceitos e recusados de cada linha da tabela da FR-002.

**Reorganização e documentação**

- **FR-011**: Todas as classes atuais DEVEM ser reorganizadas, sem mudança de comportamento, contratos, mensagens, banco ou configuração.
- **FR-012**: O histórico de alterações de cada arquivo movido DEVE continuar rastreável.
- **FR-013**: A regra e a tabela de destinos DEVEM constar nas instruções do projeto, e as referências a caminhos antigos em documentos vigentes DEVEM ser corrigidas.

### Key Entities

- **Papel da classe**: dado, lógica ou exceção, com o tipo específico que define o destino.
- **Regra de destino**: liga pacote e papel a um subpacote.
- **Violação**: arquivo fora do lugar, com motivo e destino.

## Success Criteria *(mandatory)*

### Measurable Outcomes

- **SC-001**: 100% das classes dos cinco módulos (120 no levantamento de 2026-12-31) ficam no subpacote correto.
- **SC-002**: 100% das tentativas de teste em pacote errado são recusadas com o destino correto, e nenhuma em pacote correto é recusada.
- **SC-003**: Todos os testes existentes continuam passando, e a cobertura não fica abaixo do mínimo de 80%.
- **SC-004**: Os contratos das duas APIs não têm nenhuma diferença depois da reorganização.
- **SC-005**: A verificação acrescenta menos de 1 segundo a cada gravação e menos de 5 segundos ao encerramento.

## Assumptions

- "Repositorys" e "entitys" foram interpretados como `repositories` e `entities`, a grafia correta em inglês.
- O pedido inclui reorganizar o código atual, por causa de "use a mesma lógica em todos os pacotes da aplicação".
- Além da regra escrita, haverá verificação automática, integrada às proteções que o projeto já tem.
- Os nomes de subpacotes não citados no pedido (`support`, `usecases`, `model`, `services`, `exceptions` e `config`) são propostas desta spec.
- Classes hoje visíveis só dentro do próprio pacote poderão precisar de visibilidade maior para serem usadas entre subpacotes. Isso será limitado ao necessário.
- Os testes acompanham o pacote da classe testada só quando dependem disso; a regra não vale para código de teste.

### Fora de escopo

- Frontend, scripts e infraestrutura.
- Renomear classes, mudar regras de negócio ou trocar a arquitetura em camadas.
- Bloquear a compilação para quem não usa o Claude Code: pela IDE, a mistura só aparece na próxima revisão do Claude Code.
