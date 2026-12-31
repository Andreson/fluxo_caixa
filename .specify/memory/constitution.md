# Constituição do Sistema de Controle de Fluxo de Caixa Diário

## Core Principles

### I. Imutabilidade Financeira (INEGOCIÁVEL)

- Lançamentos NÃO PODEM ser apagados nem ter valor, tipo ou data alterados.
- Toda correção DEVE ocorrer por estorno: um novo lançamento inverso, vinculado ao original.
- A única mudança permitida no original é a marcação de que foi estornado.
- O estorno DEVE contar no dia em que é feito; o original continua somando no próprio dia.

**Justificativa:** o histórico precisa ser auditável e o saldo, reproduzível a partir dos lançamentos.

### II. Registro Sempre Disponível

- O registro de lançamentos DEVE continuar funcionando com consolidação, relatórios ou cache fora
  do ar.
- O serviço de escrita NÃO PODE fazer chamadas síncronas ao serviço de relatórios.
- Nenhum lançamento confirmado PODE ser perdido. A tolerância de até 5% de perda vale somente para
  consultas de relatório em pico.

**Justificativa:** parar de registrar vendas custa mais ao comerciante que um relatório atrasado.

### III. Escrita e Leitura Segregadas

- PostgreSQL é o banco de escrita e a fonte de verdade. MongoDB é o banco de leitura e contém
  somente projeções e o controle das exportações.
- As projeções DEVEM ser alimentadas exclusivamente pelos eventos do outbox, entregues via
  RabbitMQ. Dual-write é proibido.
- Os serviços de leitura NÃO PODEM se conectar ao PostgreSQL, e os de escrita NÃO PODEM se
  conectar ao MongoDB.
- NÃO PODE haver dependência referencial entre os dois bancos.
- O evento DEVE conter todos os dados de que a projeção precisa, sem consulta ao lado de escrita.

**Justificativa:** a separação sustenta o isolamento de falhas do Princípio II.

### IV. Idempotência de Ponta a Ponta

- Todo registro DEVE exigir chave de idempotência, única por comerciante.
- O lançamento e seu evento DEVEM ser gravados na mesma transação.
- Valores monetários DEVEM usar tipos decimais exatos; ponto flutuante é proibido.
- O consumidor DEVE deduplicar eventos e produzir o mesmo saldo em qualquer ordem de chegada. A projeção e o registro de deduplicação DEVEM ser
  gravados de forma atômica.

**Justificativa:** retentativas são inevitáveis e não podem alterar o saldo.

### V. Testes como Definição de Pronto (INEGOCIÁVEL)

- Nenhuma tarefa está concluída sem testes automatizados escritos, executados e passando.
- Todo requisito funcional e regra de negócio DEVE ter teste automatizado.
- Domínio e casos de uso DEVEM ter no mínimo 80% de cobertura.
- Testes de integração DEVEM usar serviços reais em contêineres.
- Todo bug corrigido DEVE ganhar um teste de regressão.

**Justificativa:** erros de saldo são silenciosos e só aparecem quando verificados.

### VI. Acesso Mínimo e Isolamento por Comerciante

- Existem dois perfis: **Operador**, que cadastra e faz lançamentos, e **Gerente**, que cadastra e
  acessa relatórios. O Operador NÃO PODE acessar relatórios.
- Toda chamada REST DEVE usar TLS 1.2 ou superior e token JWT assinado em JWS, com assinatura,
  emissor, audiência e validade verificados pelo serviço. Tokens sem assinatura DEVEM ser recusados.
- Valores, descrições e corpos de requisição NÃO PODEM ir para logs, e respostas financeiras DEVEM
  proibir armazenamento em cache HTTP.
- JWE complementa o TLS e nunca o substitui. Ampliar seu uso além do registro de lançamento DEVE
  ser justificado por uma ameaça que o TLS não cubra.
- As permissões DEVEM ser validadas no servidor, e não apenas ocultadas na interface.
- Nenhum usuário PODE acessar dados de outro comerciante.
- Cada serviço DEVE ter credenciais próprias com privilégio mínimo; segredos NÃO PODEM ir para o Git.
- Somente as APIs de escrita e de relatórios e o frontend PODEM ser expostos externamente.

**Justificativa:** dados financeiros exigem limites que não dependam do comportamento do cliente.

### VII. Contratos Documentados e Operação Observável

- Todo endpoint criado ou alterado DEVE ter a documentação OpenAPI atualizada e regenerada.
- Erros de API DEVEM seguir o RFC 7807.
- Logs DEVEM ser estruturados e carregar um identificador de correlação de ponta a ponta.
- O atraso da consolidação DEVE ser medido e visível ao usuário do relatório.

**Justificativa:** em um sistema assíncrono, atraso invisível é percebido como erro.

## Restrições de Arquitetura e Estrutura

- O código DEVE ficar separado em três pastas na raiz:
  - `infra/`: ambiente local, manifestos Kubernetes e configuração de mensageria.
  - `backend/`: os quatro serviços Java.
  - `frontend/`: a interface web.
- Stack do backend: Java 25, Spring Boot 4.2.x e Maven. Os detalhes ficam no `PRD.md`.
- Stack do frontend: React, TypeScript e Vite.
- O corte diário DEVE usar o fuso do comerciante (padrão `America/Sao_Paulo`).
- O saldo inicial é zero e PODE ficar negativo.

## Fluxo de Desenvolvimento e Qualidade

- O trabalho segue a ordem spec, plan, tasks e implementação.
- A spec descreve o quê e por quê; decisões de tecnologia pertencem ao plan.
- Artefatos DEVEM ser escritos em pt-BR, mantendo os termos técnicos consagrados em inglês.
- Todo plan DEVE verificar a conformidade com esta constituição antes de gerar tarefas.

## Governance

- Esta constituição prevalece sobre o `PRD.md`, o `CLAUDE.md` e as specs em caso de conflito.
- Emendas DEVEM registrar o motivo, ser aprovadas pelo responsável do projeto e atualizar os
  documentos afetados.
- Versionamento semântico: MAJOR para remoção ou redefinição incompatível de princípio, MINOR para
  novo princípio ou expansão relevante, PATCH para ajustes de redação.
- Toda revisão DEVE verificar a conformidade; exceções DEVEM ser justificadas por escrito no plan.

**Version**: 2.3.0 | **Ratified**: 2026-12-30 | **Last Amended**: 2026-12-31
