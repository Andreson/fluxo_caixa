# Feature Specification: Exportação do Extrato em PDF

**Feature Branch**: `005-exportacao-pdf`

**Created**: 2026-12-31

**Status**: Implementada

**Input**: User description: "Crie uma feature para gerar e exportar os arquivos também no formato PDF. Use URL pré-assinada para gerar os PDFs, com TTL de 15 minutos."

## Overview

**Problema:** o extrato só sai em CSV, bom para planilhas e ruim para ler, imprimir ou enviar à contabilidade como documento.

**Objetivo:** permitir que o Gerente escolha entre CSV e PDF ao exportar o extrato e baixe o PDF por um link temporário de 15 minutos.

**Usuários:** Gerente. O Operador continua sem acesso a relatórios e exportações.

**Termos:**

- **Extrato:** lançamentos do período e dos filtros consultados, os mesmos da exportação em CSV (spec 001, FR-020).
- **Link temporário:** endereço que baixa um único arquivo, sem novo login, e deixa de funcionar no fim do prazo.

## User Scenarios & Testing *(mandatory)*

### User Story 1 - Gerar e baixar o extrato em PDF (Priority: P1)

O Gerente consulta um período, escolhe PDF, acompanha a geração e baixa o documento.

**Why this priority**: é o pedido central e entrega valor sozinho.

**Independent Test**: exportar em PDF e em CSV um período conhecido e comparar os lançamentos e os totais.

**Acceptance Scenarios**:

1. **Given** um Gerente com um período consultado, **When** escolhe PDF e pede o arquivo, **Then** vê o andamento e continua usando o sistema enquanto o arquivo é gerado.
2. **Given** um PDF pronto, **When** o Gerente aciona o download, **Then** recebe o arquivo sem precisar entrar de novo.
3. **Given** os mesmos período e filtros, sem mudanças nos lançamentos, **When** exporta em CSV e em PDF, **Then** os dois arquivos trazem os mesmos lançamentos e valores.
4. **Given** um período sem lançamentos, **When** exporta em PDF, **Then** o documento traz o cabeçalho, os totais zerados e o aviso de que não há lançamentos.
5. **Given** o painel de exportação, **When** o Gerente não escolhe um formato, **Then** o CSV vem selecionado, como hoje.

---

### User Story 2 - Link que vence em 15 minutos (Priority: P1)

O acesso ao PDF termina sozinho, para que um link esquecido não exponha dados financeiros.

**Why this priority**: o arquivo contém dados financeiros e o link funciona sem login. O prazo é o que limita a exposição.

**Independent Test**: baixar o arquivo dentro do prazo e repetir com o mesmo link depois dos 15 minutos.

**Acceptance Scenarios**:

1. **Given** um PDF pronto, **When** o Gerente vê a situação, **Then** encontra o horário em que o link vence e o aviso de que quem tiver o link consegue abrir o arquivo.
2. **Given** um PDF concluído há mais de 15 minutos, **When** alguém usa o link, **Then** o arquivo não é entregue.
3. **Given** um PDF vencido, **When** o Gerente volta ao painel, **Then** vê que o prazo terminou e pode gerar outro.
4. **Given** um Operador, ou um Gerente de outra empresa, **When** pede o link de uma exportação, **Then** o pedido é recusado.

---

### User Story 3 - Documento pronto para ler e imprimir (Priority: P2)

O contador ou o Gerente entende o documento sem precisar abrir o sistema.

**Why this priority**: é a vantagem do PDF sobre o CSV, mas um documento simples já atende à história 1.

**Independent Test**: imprimir um extrato de várias páginas e conferir identificação, totais, numeração e legibilidade.

**Acceptance Scenarios**:

1. **Given** um PDF gerado, **When** é aberto, **Then** mostra empresa, período, filtros aplicados, até quando os dados estão atualizados, data de emissão e quem o emitiu.
2. **Given** um extrato de várias páginas, **When** é impresso em A4, **Then** cada página repete o cabeçalho da tabela e traz a numeração "página X de Y".
3. **Given** um extrato com estorno, **When** é lido, **Then** o original aparece como estornado, o estorno aparece no dia em que foi feito e os dois entram nos totais.

### Edge Cases

- **Descrição longa, acentos ou símbolos:** o texto quebra de linha e aparece completo, sem cortar nem invadir outra coluna. Um símbolo que a fonte do documento não tem, como um emoji, aparece como `?`, para que a falta seja visível.
- **Extrato grande:** o PDF nunca omite lançamentos. Se não puder ser gerado por inteiro, a exportação falha com mensagem clara.
- **Falha na geração:** nenhum arquivo parcial fica disponível, e é possível tentar de novo.
- **Dados desatualizados:** o documento informa até quando os dados estão atualizados, como na tela.
- **Link aberto perto do fim do prazo:** um download já iniciado pode terminar; um novo é recusado.
- **Filtros alterados depois do pedido:** o arquivo mantém os filtros do momento do pedido.
- **Armazenamento fora do ar:** só a exportação falha. Consultas e registro de lançamentos continuam funcionando.

## Requirements *(mandatory)*

### Functional Requirements

**Geração**

- **FR-001**: O sistema DEVE permitir que o Gerente escolha CSV ou PDF ao exportar o extrato. CSV DEVE ser a opção inicial.
- **FR-002**: O PDF DEVE usar o período e os filtros da consulta, com o mesmo limite de 90 dias.
- **FR-003**: A geração NÃO DEVE bloquear o uso do sistema, e o andamento DEVE usar as mesmas situações do CSV: pendente, processando, concluída, falhou ou expirada.
- **FR-004**: O PDF DEVE conter exatamente os lançamentos que o CSV conteria para os mesmos dados, período e filtros.
- **FR-005**: O sistema NÃO DEVE entregar PDF parcial nem omitir lançamentos sem avisar.

**Conteúdo**

- **FR-006**: O cabeçalho DEVE trazer empresa, período, filtros aplicados, "atualizado até", data e hora de emissão no fuso da empresa e nome de quem emitiu.
- **FR-007**: O documento DEVE mostrar o total de entradas, o total de saídas e o resultado do recorte. NÃO DEVE mostrar saldo, com ou sem filtros.
- **FR-008**: Cada lançamento DEVE trazer data, tipo, categoria, meio de pagamento, descrição, valor e situação.
- **FR-009**: Valores e datas DEVEM seguir o padrão brasileiro, com saídas negativas. O sinal DEVE aparecer no texto, e não só pela cor.
- **FR-010**: O documento DEVE ser em A4, com cabeçalho da tabela repetido e páginas numeradas.
- **FR-011**: O texto do PDF DEVE ser selecionável e pesquisável.

**Link temporário**

- **FR-012**: O PDF DEVE ser baixado por um link temporário que dispensa novo login.
- **FR-013**: O link DEVE deixar de funcionar 15 minutos após a conclusão do arquivo. Pedir o link de novo NÃO DEVE estender esse prazo.
- **FR-014**: O link DEVE dar acesso somente àquele arquivo e somente para leitura.
- **FR-015**: Só um Gerente da mesma empresa DEVE poder obter o link, com validação no servidor.
- **FR-016**: A tela DEVE informar o horário de vencimento e avisar que quem tiver o link consegue abrir o arquivo.
- **FR-017**: O arquivo vencido DEVE ser apagado em até 24 horas e, até lá, NÃO DEVE ser acessível.

**Segurança e operação**

- **FR-018**: O sistema DEVE registrar quem pediu a exportação e quem obteve o link, com data e hora.
- **FR-019**: O link, os valores e as descrições NÃO DEVEM aparecer em registros de operação.
- **FR-020**: O armazenamento NÃO DEVE permitir acesso público; o link temporário é a única forma externa de chegar ao arquivo.
- **FR-021**: A exportação em CSV DEVE continuar como está, inclusive o download com login.
- **FR-022**: Uma falha na geração de PDF NÃO DEVE afetar o registro de lançamentos, as consultas nem a exportação em CSV.
- **FR-023**: O painel DEVE atender aos requisitos NFR-011 e NFR-012 da spec 001: uso completo a partir de 360 px, só com o teclado e WCAG 2.2 nível AA.

### Key Entities

- **Exportação**: pedido de extrato já existente. Passa a ter também o formato, CSV ou PDF.
- **Link temporário**: endereço de um único arquivo, com horário de vencimento. Pertence a uma exportação concluída.

## Success Criteria *(mandatory)*

### Measurable Outcomes

- **SC-001**: O Gerente obtém o PDF de um período já consultado com no máximo 3 ações: escolher o formato, gerar e baixar.
- **SC-002**: 95% dos extratos de até 5.000 lançamentos ficam prontos em até 60 segundos.
- **SC-003**: Em 100% dos casos testados, os lançamentos e os totais do PDF coincidem com os do CSV, com diferença de R$ 0,00.
- **SC-004**: 100% dos downloads iniciados depois dos 15 minutos são recusados.
- **SC-005**: 100% dos pedidos de link feitos por Operador ou por outra empresa são recusados.
- **SC-006**: Com a geração de PDF falhando, 100% das exportações em CSV e dos registros de lançamento continuam funcionando.
- **SC-007**: O painel de exportação passa na verificação automática de acessibilidade em 360 e 1280 px.

## Assumptions

- "Os arquivos" do pedido são o extrato, única exportação existente hoje.
- O link temporário vale só para o PDF, como pedido. O CSV mantém o download com login.
- O prazo conta da conclusão do arquivo, como já ocorre no CSV.
- O limite de 5.000 lançamentos da SC-002 é uma meta de tempo, e não um limite de tamanho.
- **Risco aceito:** durante os 15 minutos, quem receber o link abre o arquivo sem login. A FR-021 da spec 001, que restringe o arquivo a Gerentes da empresa, passa a valer para o CSV e para a obtenção do link do PDF.
- **Fora do escopo:** XLSX, envio por e-mail, assinatura digital, senha no PDF, logotipo da empresa e gráficos.

**Restrições técnicas do solicitante, a detalhar no plan:**

- O link é uma URL pré-assinada do armazenamento de exportações, com TTL de até 15 minutos.
- A credencial que assina a URL precisa valer por todo o prazo; se for temporária e vencer antes, o link também vence.
- A decisão D8 da spec 001 e o RF-006 do PRD já preveem o PDF com link temporário.
