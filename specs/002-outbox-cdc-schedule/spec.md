# Feature Specification: Modo de publicação do outbox (CDC ou SCHEDULE)

**Feature Branch**: `002-outbox-cdc-schedule`

**Created**: 2026-12-31

**Status**: Implementada

**Input**: User description: "crie uma implementacao na app producer-outbox-relay usando CDC, mantenha a implementacao com schedule e crie envs de profile para definir se o outbox vai ser feito via CDC ou SCHEDULE, use interfaces para desacoplar as implementacoes e de acordo com a variavel de ambiente de profile. chame essa env de OUTBOX_TYPE. ATUALIZE AS DOCUMENTACOES"

## Contexto

Todo lançamento confirmado gera um evento pendente, que o `producer-outbox-relay` publica para atualizar os relatórios. Hoje ele procura eventos pendentes em intervalos fixos. Esta feature acrescenta um segundo modo, que reage às mudanças registradas pelo banco de escrita, e permite escolher o modo em cada ambiente.

- **SCHEDULE**: procura eventos pendentes em intervalos fixos (comportamento atual).
- **CDC** (*Change Data Capture*): recebe do banco de escrita o aviso de cada evento confirmado.

## User Scenarios & Testing *(mandatory)*

### User Story 1 - Escolher o modo por ambiente (Priority: P1)

O responsável pela operação define `OUTBOX_TYPE` como `SCHEDULE` ou `CDC` e reinicia o serviço, que passa a usar somente o modo escolhido.

**Why this priority**: sem a escolha, o novo modo não pode ser adotado nem revertido com segurança. Também protege o comportamento atual.

**Independent Test**: iniciar o serviço com `SCHEDULE`, sem a variável e com um valor inválido, e conferir o modo ativo e a publicação.

**Acceptance Scenarios**:

1. **Given** `OUTBOX_TYPE=SCHEDULE`, **When** o serviço inicia e um lançamento é registrado, **Then** o evento é publicado como hoje e nenhum recurso do modo CDC é usado.
2. **Given** `OUTBOX_TYPE` ausente ou vazia, **When** o serviço inicia, **Then** o modo ativo é `SCHEDULE`.
3. **Given** `OUTBOX_TYPE` com valor diferente de `CDC` e `SCHEDULE`, **When** o serviço inicia, **Then** ele encerra com uma mensagem que informa os valores aceitos, sem publicar nada.
4. **Given** qualquer modo válido, **When** o serviço inicia, **Then** o modo ativo aparece no log e nas métricas.

---

### User Story 2 - Publicar eventos por CDC (Priority: P1)

Com `OUTBOX_TYPE=CDC`, cada lançamento confirmado é publicado assim que o banco registra a mudança, com as mesmas garantias do modo atual.

**Why this priority**: é o objetivo principal da feature.

**Independent Test**: com o modo CDC ativo, registrar lançamentos e um estorno, comparar o saldo com o total registrado e repetir após interromper o serviço e a mensageria.

**Acceptance Scenarios**:

1. **Given** o modo CDC ativo, **When** um lançamento é confirmado, **Then** seu evento é publicado com o mesmo conteúdo, destino e identificadores de rastreamento do modo SCHEDULE e deixa de constar como pendente.
2. **Given** um lançamento cuja transação foi desfeita, **When** o modo CDC está ativo, **Then** nenhum evento é publicado.
3. **Given** o serviço parado, **When** lançamentos são registrados e o serviço volta, **Then** todos são publicados.
4. **Given** a mensageria indisponível, **When** lançamentos são registrados, **Then** o registro continua funcionando, os eventos ficam pendentes e são publicados após o retorno, sem intervenção.
5. **Given** o serviço interrompido entre a publicação e a confirmação, **When** ele volta, **Then** o evento pode ser reenviado, mas o saldo não muda.
6. **Given** o modo CDC ativo e nenhum lançamento novo, **When** o gerente consulta o relatório, **Then** o horário "atualizado até" continua avançando.

---

### User Story 3 - Trocar de modo sem perder eventos (Priority: P2)

O responsável pela operação alterna entre os modos, em qualquer sentido, mesmo com eventos pendentes.

**Why this priority**: torna a adoção reversível se o CDC apresentar problema.

**Independent Test**: acumular eventos pendentes, trocar o modo nos dois sentidos e conferir que todos foram publicados e que o saldo está correto.

**Acceptance Scenarios**:

1. **Given** eventos pendentes acumulados em SCHEDULE, **When** o serviço reinicia em CDC, **Then** os eventos anteriores e os novos são publicados.
2. **Given** eventos pendentes acumulados em CDC, **When** o serviço reinicia em SCHEDULE, **Then** todos são publicados.
3. **Given** a troca de CDC para SCHEDULE concluída pelo procedimento documentado, **When** o serviço permanece em SCHEDULE, **Then** o banco de escrita não acumula histórico de mudanças à espera do CDC.
4. **Given** uma atualização gradual com uma instância em cada modo, **When** ambas publicam por alguns instantes, **Then** nenhum evento é perdido e o saldo permanece correto.

---

### User Story 4 - Entender e operar os dois modos (Priority: P3)

Quem mantém o sistema encontra na documentação como escolher, configurar, monitorar e reverter cada modo.

**Why this priority**: os documentos atuais descrevem somente a busca periódica e afirmam que não há CDC.

**Independent Test**: uma pessoa que não participou da implementação alterna os modos no ambiente local usando só a documentação.

**Acceptance Scenarios**:

1. **Given** a feature concluída, **When** a documentação é lida, **Then** ela explica os dois modos, a variável `OUTBOX_TYPE`, o valor padrão, os pré-requisitos do CDC, a troca, a reversão e quando usar cada um.
2. **Given** os documentos e diagramas existentes, **When** são revisados, **Then** nenhum trecho contradiz a existência dos dois modos.

### Edge Cases

- **CDC parado por muito tempo:** o banco guarda histórico até a retomada. Esse acúmulo tem limite, para não esgotar o disco nem interromper o registro de lançamentos.
- **Posição de leitura perdida ou histórico descartado:** o serviço recupera os eventos a partir dos que constam como pendentes, sem exigir correção manual dos dados.
- **Banco sem os pré-requisitos do CDC:** o serviço não troca de modo sozinho; fica como não pronto e informa o que falta.
- **Conexão com o banco interrompida:** o CDC reconecta sozinho e recupera os eventos pendentes.
- **Várias instâncias:** nos dois modos, todas trabalham ao mesmo tempo em eventos diferentes; se uma cair, as demais continuam.
- **Evento inválido:** é separado para correção manual, sem impedir a publicação dos demais.
- **Conexão rompida sem aviso:** o serviço percebe em até um minuto e reconecta; até lá, a busca de segurança publica.
- **Atualização de um evento já gravado** (por exemplo, a marcação de publicado): não gera nova publicação.
- **Mensagem recusada pela mensageria:** o evento continua pendente e é tentado de novo, sem impedir a publicação dos demais.
- **Primeira ativação com base existente:** eventos já publicados não são enviados de novo.

## Requirements *(mandatory)*

### Functional Requirements

**Seleção do modo**

- **FR-001**: O serviço MUST escolher o modo de publicação pela variável de ambiente `OUTBOX_TYPE`, com os valores `CDC` e `SCHEDULE`, sem diferenciar maiúsculas de minúsculas.
- **FR-002**: O serviço MUST usar `SCHEDULE` quando a variável estiver ausente ou vazia.
- **FR-003**: O serviço MUST recusar a inicialização com valor inválido e informar os valores aceitos.
- **FR-004**: Cada instância MUST manter exatamente um modo ativo; o outro não pode consumir recursos nem exigir configuração.
- **FR-005**: O serviço MUST NOT trocar de modo automaticamente em caso de falha.
- **FR-006**: Os dois modos MUST seguir um mesmo contrato interno, de forma que alterar ou acrescentar um modo não exija mudar o outro nem as regras comuns de publicação.

**Publicação**

- **FR-007**: O modo SCHEDULE MUST manter o comportamento atual.
- **FR-008**: O modo CDC MUST publicar somente eventos de transações confirmadas.
- **FR-009**: Os dois modos MUST produzir mensagens equivalentes em conteúdo, destino e identificadores, sem mudança para os consumidores.
- **FR-010**: Os dois modos MUST garantir a entrega ao menos uma vez e só considerar publicado o evento confirmado pela mensageria.
- **FR-011**: Os dois modos MUST manter a situação do evento (pendente ou publicado) na mesma fonte, para permitir a troca.
- **FR-012**: O modo CDC MUST publicar os eventos pendentes anteriores à sua ativação e retomar após qualquer parada.
- **FR-013**: O modo CDC MUST repetir as publicações que falharem, com espera crescente e sem desistir.
- **FR-014**: O aviso periódico que sustenta o "atualizado até" MUST funcionar nos dois modos.
- **FR-015**: Os dois modos MUST permitir várias instâncias dividindo o trabalho, sem perder eventos nem alterar o saldo, e sem configuração por instância. O aviso periódico (FR-014) MUST ser enviado uma vez por ciclo, e não por instância.

**Proteção do registro de lançamentos**

- **FR-016**: Nenhuma falha ou parada do CDC MUST impedir o registro de lançamentos.
- **FR-017**: O histórico retido pelo banco para o CDC MUST ter limite configurado; ao atingi-lo, o banco descarta o histórico e o serviço se recupera pelos eventos pendentes.
- **FR-018**: MUST existir procedimento documentado e testado para desativar o CDC sem deixar histórico retido.

**Segurança e operação**

- **FR-019**: As permissões adicionais do CDC MUST ficar em credencial própria e com o menor privilégio possível; o modo SCHEDULE MUST NOT receber permissões novas.
- **FR-020**: Valores, descrições e conteúdo de eventos MUST NOT aparecer nos logs em nenhum modo.
- **FR-021**: O serviço MUST expor o modo ativo e a quantidade de eventos pendentes nos dois modos e, no CDC, o atraso de leitura e o histórico retido.
- **FR-022**: A indicação de prontidão MUST refletir se o modo ativo consegue ler eventos.

**Documentação**

- **FR-023**: MUST ser atualizados o `PRD.md`, o `CLAUDE.md`, o diagrama C2 e os artefatos da spec 001 que descrevem a publicação do outbox. A decisão e suas alternativas MUST ser registradas.
- **FR-024**: Os arquivos de configuração e scripts do ambiente local MUST incluir `OUTBOX_TYPE` e permitir executar os dois modos.

### Key Entities

- **Evento do outbox**: evento gravado com o lançamento. Tem identificador, empresa, sequência, tipo, conteúdo e situação (pendente ou publicado). Não muda nesta feature.
- **Modo de publicação**: forma de descobrir eventos a publicar, `CDC` ou `SCHEDULE`. É definido na inicialização.
- **Posição de leitura do CDC**: ponto do histórico de mudanças até onde os eventos foram tratados. Vale enquanto a conexão está aberta; após uma parada, a retomada usa os eventos pendentes.

## Success Criteria *(mandatory)*

### Measurable Outcomes

- **SC-001**: Nos dois modos, após registrar 1.000 lançamentos com uma parada do serviço e uma da mensageria, a diferença entre o total registrado e o saldo é R$ 0,00.
- **SC-002**: No modo CDC, 95% dos eventos são publicados em até 500 ms após a confirmação do lançamento, em condições normais.
- **SC-003**: Nos dois modos, 95% dos lançamentos aparecem no relatório em até 60 segundos.
- **SC-004**: A troca de modo, em qualquer sentido, exige somente mudar a configuração, seguir o procedimento documentado e reiniciar, com 0 eventos perdidos.
- **SC-005**: Com o CDC parado por 30 minutos, 100% dos registros de lançamento continuam sendo aceitos e, após o retorno, os pendentes são publicados em até 15 minutos.
- **SC-006**: Todos os testes atuais da publicação continuam passando no modo SCHEDULE, e os cenários de garantia são executados nos dois modos.
- **SC-007**: Uma pessoa alterna os modos no ambiente local em até 10 minutos usando só a documentação.
- **SC-008**: Com 3 instâncias, todas publicam eventos, a vazão é maior que a de uma e a queda de uma delas não causa perda.

## Assumptions

- `SCHEDULE` é o padrão, para que os ambientes atuais não mudem ao receber a nova versão.
- "Profile" significa a configuração do ambiente: `OUTBOX_TYPE` é a única chave de escolha, sem uma segunda variável para o mesmo fim.
- A escolha vale para a instância inteira e só muda com reinicialização.
- O CDC substitui apenas a forma de descobrir eventos. O caminho continua sendo outbox e RabbitMQ, conforme o Princípio III da constituição; o CDC não escreve no banco de leitura.
- O CDC funciona dentro do `producer-outbox-relay`, sem novo serviço nem nova plataforma de mensageria. A tecnologia de captura será decidida no plan.
- O modo CDC pode fazer uma busca de segurança, menos frequente, por eventos pendentes; ela atende às novas tentativas e à recuperação.
- A ordem de entrega continua não garantida, pois a consolidação já produz o mesmo saldo em qualquer ordem.
- Ativar o CDC pode exigir configurar e reiniciar o banco de escrita uma vez.

## Fora do escopo

- Trocar de modo sem reiniciar.
- Capturar mudanças de outras tabelas.
- Alterar a consolidação, os relatórios ou o contrato dos eventos.
- Limpar ou arquivar eventos já publicados.
