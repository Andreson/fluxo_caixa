# Research: Modo de publicação do outbox

**Data**: 2026-12-31 | **Spec**: [spec.md](./spec.md)

## C1. Tecnologia de captura

**Decisão**: replicação lógica do PostgreSQL, lida pelo driver JDBC já usado no projeto, com o plugin nativo `pgoutput`.

**Justificativa**: não acrescenta serviço, extensão no banco nem biblioteca.

**Alternativas**: Debezium com Kafka Connect (nova plataforma, contra o PRD e a constituição); Debezium Engine embutido (dezenas de dependências e controle de posição próprio para ler uma única tabela); `LISTEN/NOTIFY` (não lê o log, e o aviso se perde com o serviço parado).

## C2. O CDC descobre, o código comum publica

**Decisão**: a publicação `outbox_cdc` expõe só a coluna `id` e só `INSERT`. O modo CDC recebe os ids e chama o mesmo caso de uso do modo SCHEDULE, que bloqueia as linhas pendentes, publica, espera a confirmação e marca `PUBLISHED`.

**Justificativa**: as mensagens são idênticas nos dois modos, a troca não perde eventos e os valores financeiros não passam pelo canal de captura. Marcar como publicado é um `UPDATE`, que não volta pelo CDC.

**Custo aceito**: uma leitura por chave primária a cada lote.

## C3. Slot temporário, sem histórico retido

**Decisão**: slot de replicação **temporário**. O PostgreSQL o apaga quando a conexão termina. A retomada usa os eventos `PENDING`, e não a posição do log. `max_slot_wal_keep_size` limita a retenção enquanto a conexão está aberta.

**Justificativa**: a tabela de outbox já guarda o que falta publicar; um slot permanente repetiria essa informação e, com o serviço parado, acumularia log até encher o disco e derrubar o registro de lançamentos (Princípio II). Desativar o CDC não exige limpeza.

**Alternativa**: slot permanente (exige limite, alarme e remoção manual, sem ganho aqui).

## C4. Busca de segurança

**Decisão**: no modo CDC, buscar pendentes ao conectar e a cada 10 s, com a mesma consulta do SCHEDULE.

**Justificativa**: cobre o acúmulo anterior, novas tentativas, perda do slot e o período de reconexão. Mesmo sem o CDC, o atraso fica dentro dos 60 s.

## C5. Evento avisado antes de ficar visível

**Decisão**: se o id recebido ainda não aparece na consulta, tentar de novo a cada 20 ms, por até 1 s; depois, a busca de segurança assume.

**Justificativa**: o PostgreSQL pode enviar o commit pelo log um instante antes de torná-lo visível às outras sessões. Sem isso, alguns eventos esperariam até 10 s.

## C6. Várias instâncias

**Decisão**: o nome do slot é fixo. Quem não consegue criá-lo fica de reserva, tenta de novo a cada 5 s e mantém a busca de segurança. O bloqueio das linhas (`SKIP LOCKED`) evita repetição entre instâncias e entre modos.

## C7. Seleção e desacoplamento

**Decisão**: a interface `EstrategiaOutbox` tem duas implementações, `OutboxSchedule` e `OutboxCdc`. `ConfiguracaoOutbox` cria somente a que `OUTBOX_TYPE` indicar.

**Justificativa**: o modo inativo não abre conexão nem exige credencial. `OUTBOX_TYPE` é a única chave; um perfil do Spring para o mesmo fim permitiria configurações contraditórias.

## C8. Credencial

**Decisão**: usuário `outbox_cdc`, com `REPLICATION` e sem acesso às tabelas. O `outbox_relay` não muda.

**Risco aceito**: no PostgreSQL, `REPLICATION` vale para o servidor inteiro: quem tiver essa senha pode ler outras mudanças pelo log. Por isso a credencial é separada e só deve ser entregue a ambientes em modo CDC. No Amazon RDS, usar `rds.logical_replication=1` e o papel `rds_replication`.

## Quando usar cada modo

| | SCHEDULE | CDC |
| :-- | :-- | :-- |
| Atraso típico de publicação | até 1 s | milissegundos |
| Pré-requisitos no banco | nenhum | `wal_level=logical`, publicação e usuário com `REPLICATION` |
| Consultas sem movimento | 1 por segundo | 1 a cada 10 s |
| Indicado para | padrão; volume atual | menor atraso ou menos consultas ao banco |

O limite de 60 s da spec 001 é atendido pelos dois, por isso `SCHEDULE` continua sendo o padrão.
