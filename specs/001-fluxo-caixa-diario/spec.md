# Feature Specification: Controle de Fluxo de Caixa Diário

**Feature Branch**: `001-fluxo-caixa-diario`

**Created**: 2026-12-30

**Status**: Implementada, exceto o JWE (segundo MVP)

**Input**: Comerciante registra créditos e débitos, corrige erros por estorno e consulta o saldo diário consolidado, com filtros e exportação. O registro continua funcionando mesmo com a consolidação ou os relatórios fora do ar. Dois perfis: Operador e Gerente. Origem: `PRD.md` e decisões do usuário em 2026-12-30.

## Overview

**Problema:** o comerciante precisa registrar entradas e saídas sem interrupção e confiar no saldo de cada dia.

**Objetivo:** oferecer registro sempre disponível, histórico imutável e saldo diário consolidado com atraso conhecido.

**Perfis:**

| Ação | Operador | Gerente |
| :--- | :---: | :---: |
| Registrar lançamento | Sim | Sim |
| Criar e inativar categoria | Sim | Sim |
| Ver os próprios lançamentos recentes, sem saldo | Sim | Sim |
| Ver lançamentos recentes de todo o comerciante | Não | Sim |
| Estornar lançamento | Não | Sim |
| Consultar saldo e relatórios | Não | Sim |
| Exportar extrato | Não | Sim |

## Clarifications

### Session 2026-12-31

- Q: O que deve acontecer quando o usuário recarrega a página ou perde a sessão com um lançamento em "situação não confirmada"? → A: Avisar antes de sair da página e, na volta, pedir que confira os lançamentos recentes antes de registrar de novo; nenhum valor ou descrição fica guardado no navegador.
- Q: Em quais tamanhos de tela o sistema precisa funcionar por completo? → A: Celular e computador: todas as telas funcionam a partir de 360 px de largura, sem perder funções.
- Q: Qual período a tela de saldo deve mostrar assim que o gerente a abre? → A: Hoje e os 7 dias anteriores, a mesma janela dos lançamentos retroativos.
- Q: Depois de quanto tempo sem uso o sistema deve encerrar a sessão do usuário? → A: 30 minutos, com aviso 1 minuto antes.
- Q: Que nível de acessibilidade as telas precisam atender? → A: WCAG 2.2 nível AA, com verificação automática em todas as telas e teste das ações principais só com o teclado.

## User Scenarios & Testing *(mandatory)*

### User Story 1 - Registrar crédito ou débito (Priority: P1)

O operador ou o gerente registra uma entrada ou saída, com valor, data, categoria e meio de pagamento, e recebe a confirmação imediata.

**Why this priority**: sem lançamentos não há fluxo de caixa, e parar o registro interrompe a operação do comerciante.

**Independent Test**: registrar lançamentos com a consolidação e os relatórios desligados e verificar que todos são confirmados.

**Acceptance Scenarios**:

1. **Given** um operador autenticado, **When** registra um crédito de R$ 100,00 com dados válidos, **Then** recebe a confirmação e o lançamento aparece entre os seus lançamentos recentes.
2. **Given** um lançamento confirmado, **When** a mesma solicitação é reenviada, **Then** o registro original é devolvido, sem duplicação.
3. **Given** um lançamento confirmado, **When** a mesma chave de idempotência é usada com dados diferentes, **Then** a solicitação é recusada como conflito e nada é gravado.
4. **Given** consolidação e relatórios fora do ar, **When** um lançamento válido é enviado, **Then** ele é confirmado normalmente.
5. **Given** um valor zero, negativo ou com mais de 2 casas decimais, **When** é enviado, **Then** é recusado com o motivo.

---

### User Story 2 - Consultar o saldo diário consolidado (Priority: P1)

O gerente consulta, por período, saldo de abertura, créditos, débitos e saldo de fechamento de cada dia.

**Why this priority**: é o resultado que o comerciante busca ao registrar lançamentos.

**Independent Test**: registrar um conjunto conhecido de lançamentos e comparar o saldo exibido com a soma esperada.

**Acceptance Scenarios**:

1. **Given** um comerciante sem lançamentos anteriores, **When** registra crédito de R$ 100,00 e débito de R$ 130,00 no dia, **Then** o dia mostra abertura R$ 0,00, créditos R$ 100,00, débitos R$ 130,00 e fechamento -R$ 30,00.
2. **Given** um dia sem movimento, **When** é consultado, **Then** mostra créditos e débitos zerados e repete o saldo anterior.
3. **Given** qualquer consulta, **When** o resultado é exibido, **Then** mostra "atualizado até HH:MM" no fuso do comerciante.
4. **Given** lançamentos que não puderam ser consolidados, **When** o saldo é consultado, **Then** o relatório indica "saldo incompleto" e o horário não avança além do último ponto totalmente aplicado.
5. **Given** um operador, **When** tenta acessar o saldo, **Then** o acesso é negado.
6. **Given** um gerente autenticado, **When** abre a tela de saldo, **Then** vê, sem escolher nada, hoje e os 7 dias anteriores.

---

### User Story 3 - Estornar um lançamento (Priority: P2)

O gerente corrige um erro estornando o lançamento, com motivo obrigatório, sem apagar o histórico.

**Why this priority**: erros são inevitáveis, e o estorno é a única forma de correção.

**Independent Test**: estornar um lançamento do dia anterior e verificar os saldos dos dois dias.

**Acceptance Scenarios**:

1. **Given** um crédito de R$ 100,00 feito ontem, **When** o gerente o estorna hoje, **Then** ontem mantém os R$ 100,00, hoje recebe um débito de R$ 100,00 e o original aparece como estornado.
2. **Given** um lançamento já estornado, **When** há nova tentativa, **Then** ela é recusada.
3. **Given** um lançamento que é um estorno, **When** se tenta estorná-lo, **Then** a tentativa é recusada.
4. **Given** um operador, **When** tenta estornar, **Then** o acesso é negado.

---

### User Story 4 - Lançar com data retroativa (Priority: P2)

O usuário registra hoje um lançamento esquecido de até 7 dias atrás, e os saldos seguintes são recalculados.

**Why this priority**: esquecimentos são comuns e, sem isso, o saldo diário não reflete a realidade.

**Independent Test**: lançar com data de 3 dias atrás e conferir esse dia e todos os seguintes.

**Acceptance Scenarios**:

1. **Given** saldos já consolidados, **When** um crédito de R$ 50,00 é lançado com data de 3 dias atrás, **Then** o fechamento daquele dia e de todos os seguintes aumenta R$ 50,00.
2. **Given** um dia encerrado cujo saldo mudou por lançamento retroativo, **When** o gerente o consulta, **Then** vê um aviso de saldo alterado e os lançamentos que o causaram.
3. **Given** uma data futura ou anterior a 7 dias corridos, **When** o lançamento é enviado, **Then** é recusado com o motivo.

---

### User Story 5 - Filtrar e agrupar o relatório (Priority: P2)

O gerente filtra por tipo, categoria e meio de pagamento e agrupa por dia, semana ou mês.

**Why this priority**: explica de onde vem o resultado, mas depende do saldo básico.

**Independent Test**: aplicar cada filtro e agrupamento a um conjunto conhecido e comparar os totais.

**Acceptance Scenarios**:

1. **Given** um filtro por tipo, categoria ou meio de pagamento, **When** o relatório é exibido, **Then** mostra créditos, débitos e resultado do recorte, sem saldo de abertura ou fechamento.
2. **Given** agrupamento mensal sem outros filtros, **When** é exibido, **Then** a abertura é a do primeiro dia do grupo e o fechamento é o do último.
3. **Given** um período superior a 90 dias, **When** é solicitado, **Then** é recusado com orientação para reduzi-lo.

---

### User Story 6 - Exportar o extrato em CSV (Priority: P3)

O gerente solicita o extrato detalhado, acompanha o andamento e baixa o arquivo.

**Why this priority**: atende à contabilidade externa, mas não impede o uso diário.

**Independent Test**: exportar um período conhecido e comparar as linhas com os lançamentos registrados.

**Acceptance Scenarios**:

1. **Given** um período válido, **When** o gerente solicita a exportação, **Then** recebe imediatamente o acompanhamento, com situação pendente, processando, concluída, falhou ou expirada.
2. **Given** uma exportação concluída, **When** passam 15 minutos, **Then** o link deixa de funcionar e é preciso solicitar novamente.
3. **Given** um período sem lançamentos, **When** é exportado, **Then** o arquivo contém só o cabeçalho.

---

### User Story 7 - Manter categorias (Priority: P3)

Operador e gerente criam e inativam categorias do comerciante.

**Why this priority**: uma carga inicial de categorias já sustenta o registro.

**Independent Test**: criar uma categoria, usá-la, inativá-la e conferir que o histórico não muda.

**Acceptance Scenarios**:

1. **Given** um nome já usado no comerciante, **When** se cria outra categoria com ele, **Then** é recusada.
2. **Given** uma categoria inativa, **When** se registra um novo lançamento, **Then** ela não pode ser escolhida, mas continua nos relatórios passados.

### Edge Cases

- **Resposta perdida na rede:** a interface mostra "situação não confirmada" e reenvia com a mesma chave, nunca com uma nova.
- **Saída da página ou perda da sessão com situação não confirmada:** a interface avisa antes de sair e, na volta, pede que o usuário confira os lançamentos recentes antes de registrar de novo.
- **Reenvio após a meia-noite ou após o prazo retroativo:** a chave é verificada antes da data, e o registro original é devolvido.
- **Várias abas abertas:** o uso em uma aba mantém a sessão das demais, e o encerramento vale para todas.
- **Dois envios simultâneos iguais:** um único lançamento, com a mesma resposta para ambos.
- **Dois gerentes estornando ao mesmo tempo:** só um estorno é aceito.
- **Estorno de lançamento com categoria inativa:** permitido; herda categoria e meio de pagamento do original.
- **Relatórios fora do ar:** a tela informa indisponibilidade e nunca mostra saldo zero; o registro continua utilizável.
- **Texto que uma planilha interpretaria como fórmula:** é neutralizado no arquivo exportado.
- **Recurso de outro comerciante:** a resposta é "não encontrado", sem revelar que existe.
- **Falha durante a exportação:** nenhum arquivo parcial é disponibilizado, e é possível tentar de novo.

## Requirements *(mandatory)*

### Functional Requirements

**Registro**

- **FR-001**: O sistema DEVE permitir que Operador e Gerente registrem créditos e débitos com valor, data, categoria e meio de pagamento obrigatórios e descrição opcional.
- **FR-002**: O sistema DEVE aceitar somente valores maiores que zero, com até 2 casas decimais, em reais.
- **FR-003**: O sistema DEVE exigir uma chave de idempotência única por comerciante em registros e estornos.
- **FR-004**: O sistema DEVE devolver o registro original quando chave e dados se repetem e recusar a mesma chave com dados diferentes.
- **FR-005**: O sistema DEVE aceitar datas de hoje até 7 dias corridos atrás, inclusive, e recusar datas futuras.
- **FR-006**: O sistema DEVE determinar o dia corrente no servidor, no fuso do comerciante, no recebimento da solicitação.
- **FR-007**: O sistema DEVE impedir a exclusão de lançamentos e a alteração de valor, tipo ou data.
- **FR-008**: O sistema DEVE mostrar a cada usuário os próprios lançamentos dos últimos 7 dias, sem saldo nem totais, e ao Gerente os de todo o comerciante.

**Estorno**

- **FR-009**: O sistema DEVE permitir que somente o Gerente estorne, sempre pelo valor total e com motivo obrigatório.
- **FR-010**: O estorno DEVE ser um lançamento de tipo inverso, vinculado ao original, contado no dia em que é feito e sem limite de idade do original.
- **FR-011**: O sistema DEVE marcar o original como estornado e mantê-lo na soma do próprio dia.
- **FR-012**: O sistema DEVE recusar um segundo estorno do mesmo lançamento e o estorno de um estorno.

**Consolidação e consulta**

- **FR-013**: O sistema DEVE calcular, por dia, abertura, créditos, débitos, fechamento e quantidade de lançamentos, partindo de saldo zero e admitindo saldo negativo.
- **FR-014**: Todo lançamento confirmado DEVE compor o saldo exatamente uma vez, mesmo após falha ou reprocessamento.
- **FR-015**: Um lançamento retroativo DEVE recalcular o saldo do dia e de todos os seguintes.
- **FR-016**: O sistema DEVE sinalizar dias encerrados cujo saldo mudou por lançamento retroativo e listar os lançamentos causadores.
- **FR-017**: O sistema DEVE exibir até que horário os lançamentos foram totalmente consolidados e indicar saldo incompleto quando houver pendência.
- **FR-018**: O sistema DEVE permitir consultas de até 90 dias, com filtros por tipo, categoria e meio de pagamento, combináveis, e agrupamento por dia, semana ou mês. Ao abrir, a tela de saldo DEVE mostrar hoje e os 7 dias anteriores, no fuso do comerciante, por dia e sem filtros.
- **FR-019**: Com filtro por tipo, categoria ou meio de pagamento, o sistema DEVE exibir apenas os totais e o resultado do recorte, sem saldo de abertura ou fechamento.

**Exportação**

- **FR-020**: O sistema DEVE permitir que o Gerente exporte o extrato detalhado em CSV, com o período e os filtros da consulta, sem bloquear o uso. A [spec 005](../005-exportacao-pdf/spec.md) acrescenta o PDF.
- **FR-021**: O arquivo DEVE ficar disponível por 15 minutos após a conclusão, somente para Gerentes do mesmo comerciante. No PDF, essa restrição vale para obter o link, que depois dispensa login ([spec 005](../005-exportacao-pdf/spec.md), FR-012 a FR-016).
- **FR-022**: O sistema DEVE neutralizar, no arquivo, textos interpretáveis como fórmula.

**Acesso e cadastro**

- **FR-023**: O sistema DEVE exigir autenticação e validar o perfil no servidor em toda operação.
- **FR-024**: O sistema DEVE impedir o acesso a dados de outro comerciante.
- **FR-025**: O sistema DEVE permitir que Operador e Gerente criem e inativem categorias, com nome único por comerciante e sem exclusão ou renomeação.
- **FR-026**: O sistema DEVE registrar autor e horário de lançamentos, estornos, exportações e acessos negados.
- **FR-027**: O sistema DEVE oferecer interface web com quatro telas: entrada, novo lançamento, lançamentos recentes e saldo diário com filtros e exportação. A manutenção de categorias fica na tela de novo lançamento.
- **FR-028**: Enquanto houver lançamento em situação não confirmada, a interface DEVE avisar antes de sair da página. Se a página for recarregada ou a sessão terminar, DEVE orientar, na volta, a conferência dos lançamentos recentes. O navegador PODE guardar apenas a indicação de que há uma pendência, nunca valor, descrição ou outro dado do lançamento.
- **FR-029**: O sistema DEVE encerrar a sessão após 30 minutos sem uso, para os dois perfis, e avisar 1 minuto antes, com opção de continuar. Renovação automática da credencial NÃO conta como uso. Depois do encerramento, os dados financeiros DEVEM sair da tela e uma nova autenticação DEVE ser exigida.

### Non-Functional Requirements

- **NFR-001**: O registro DEVE permanecer disponível com consolidação e relatórios parados.
- **NFR-002**: Os relatórios DEVEM suportar 50 consultas por segundo durante 10 minutos, com pelo menos 95% de respostas corretas. As demais DEVEM falhar de forma explícita, nunca com valores errados.
- **NFR-003**: Sob a carga da NFR-002, 95% das consultas DEVEM responder em até 400 ms. Somente com o cache desativado, o limite é de 500 ms (decidido em 2026-12-31).
- **NFR-004**: 95% dos lançamentos DEVEM aparecer no saldo exibido em até 60 segundos após a confirmação, inclusive em dias passados.
- **NFR-005**: A tolerância de perda NÃO se aplica a lançamentos: a perda de confirmados DEVE ser zero.
- **NFR-006**: Dados DEVEM ser criptografados em trânsito e em repouso, e a credencial de acesso DEVE ser assinada, de modo que qualquer adulteração leve à recusa da chamada.
- **NFR-007**: Cada lançamento DEVE ser rastreável do registro até o saldo por um único identificador.
- **NFR-008**: Metas operacionais mensais: 99,9% das tentativas válidas de registro e 99,5% das consultas válidas atendidas. Não são critério de aceite local.
- **NFR-009**: Valores, descrições e o conteúdo das solicitações NÃO DEVEM aparecer em registros de operação, e respostas financeiras NÃO DEVEM ficar armazenadas em intermediários ou no navegador.
- **NFR-010** *(segundo MVP)*: O conteúdo do registro de lançamento DEVE poder ser cifrado do navegador até o serviço, de modo que intermediários não o leiam. Não se aplica a consultas nem respostas.
- **NFR-011**: Todas as telas DEVEM funcionar por completo no navegador do celular e do computador, a partir de 360 px de largura, sem perda de funções nem rolagem horizontal da página. Tabelas largas PODEM rolar dentro da própria área.
- **NFR-012**: Todas as telas DEVEM atender à WCAG 2.2 nível AA. Os testes DEVEM incluir verificação automática em cada tela e a conclusão, só com o teclado, de entrada, registro, estorno, consulta e exportação.

### Key Entities

- **Comerciante**: dono dos dados; possui fuso horário, padrão `America/Sao_Paulo`.
- **Usuário**: pertence a um comerciante e tem um perfil, Operador ou Gerente.
- **Categoria**: classifica lançamentos; pertence ao comerciante e pode estar ativa ou inativa.
- **Meio de pagamento**: lista fixa, comum a todos os comerciantes.
- **Lançamento**: crédito ou débito com valor, data de competência, instante de registro, autor, situação e, no estorno, vínculo ao original e motivo.
- **Saldo diário**: abertura, créditos, débitos, fechamento e aviso de alteração de um dia.
- **Exportação**: pedido de extrato com período, filtros, situação e validade.

## Success Criteria *(mandatory)*

### Measurable Outcomes

- **SC-001**: Com consolidação e relatórios parados por 30 minutos, 100% dos lançamentos válidos são confirmados.
- **SC-002**: Até 15 minutos após o retorno, a diferença entre o saldo e a soma dos lançamentos confirmados é de R$ 0,00.
- **SC-003**: Com 50 consultas por segundo durante 10 minutos, no máximo 5% falham e nenhuma retorna valor incorreto.
- **SC-004**: 95% dos lançamentos aparecem no saldo em até 60 segundos.
- **SC-005**: Reenviar 1.000 solicitações já confirmadas não cria nenhum lançamento adicional.
- **SC-006**: 100% das tentativas de acesso a outro comerciante ou a função não permitida ao perfil são negadas.
- **SC-007**: Um usuário treinado registra um lançamento em até 30 segundos.
- **SC-008**: Nas quatro telas, em 360 px e em 1280 px de largura, a verificação automática não encontra nenhuma violação de WCAG 2.2 nível AA.

## Assumptions & Out-of-Scope

### Premissas

- Somente o Gerente estorna (confirmado pelo usuário em 2026-12-30).
- "Cadastrar" significa cadastrar categorias e lançamentos, para os dois perfis (confirmado pelo usuário em 2026-12-30). Usuários, comerciantes e meios de pagamento vêm pré-configurados.
- O fuso do comerciante não muda após o primeiro lançamento.
- A semana começa na segunda-feira; semanas e meses incompletos mostram apenas os dias do período.
- A janela de 7 dias vale para os dois perfis.
- Os 30 minutos da SC-001, os 15 minutos da SC-002 e os 30 segundos da SC-007 são metas definidas no alinhamento inicial.
- O código será organizado em `infra`, `backend` e `frontend`, por decisão do usuário.

### Incrementos

| Incremento | Decisão |
| :--- | :--- |
| Lista dos próprios lançamentos para o operador | Aprovado (FR-008) |
| Aviso de saldo alterado em dia encerrado | Aprovado (FR-016) |
| Corrigir em uma ação (estorno mais novo lançamento) | Adiado |

### Fora de escopo

- Exportação em XLSX e PDF.
- Edição de lançamentos, estorno parcial e estorno de estorno.
- Saldo inicial configurável e fechamento formal de dia.
- Autocadastro, gestão de usuários e cadastro de comerciantes pela interface.
- Várias lojas, várias moedas, conciliação bancária, integração com PDV e importação em lote.
- Gráficos, notificações, aplicativo móvel instalável e uso offline.
- Provisionamento real em nuvem e histórico analítico acima de 1 ano.
