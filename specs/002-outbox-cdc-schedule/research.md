# Research: Modo de publicação do outbox

**Data**: 2026-12-31 | **Spec**: [spec.md](./spec.md)

## C1. Tecnologia de captura

**Decisão**: replicação lógica do PostgreSQL, lida pelo driver JDBC já usado no projeto, com o plugin nativo `pgoutput`.

**Justificativa**: não acrescenta serviço, extensão no banco nem biblioteca.

**Alternativas**: Debezium com Kafka Connect (nova plataforma, contra o PRD e a constituição); Debezium Engine embutido (dezenas de dependências e controle de posição próprio para ler uma única tabela); `LISTEN/NOTIFY` (não lê o log, e o aviso se perde com o serviço parado).

## C2. O CDC avisa, o código comum publica

**Decisão**: a publicação `outbox_cdc` expõe só a coluna `id` e só `INSERT`. O aviso apenas acorda a instância, que então executa o mesmo caso de uso do modo SCHEDULE: reservar um lote de pendentes, publicar, esperar a confirmação e marcar `PUBLISHED`.

**Justificativa**: as mensagens são idênticas nos dois modos, a troca não perde eventos e os valores financeiros não passam pelo canal de captura. Marcar como publicado é um `UPDATE`, que não volta pelo CDC. Como o aviso não diz quem publica, várias instâncias podem recebê-lo (C6).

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

**Decisão**: cada instância abre o próprio slot temporário, com nome único, e recebe todos os avisos. O lote é reservado com `FOR UPDATE SKIP LOCKED`, então cada uma leva eventos diferentes. Não há líder nem configuração por réplica.

**Justificativa**: escala mudando só o número de réplicas, e a queda de uma não exige que outra assuma. Nas medições locais, três instâncias publicaram de 1,5 a 2,1 vezes mais que uma ([resultados](../../docs/decisoes/outbox-cdc.md)).

**Custo aceito**: o PostgreSQL decodifica o log uma vez por instância. Limite recomendado no CDC: 5 réplicas. Cada uma usa um slot e um `wal_sender`; reservar o dobro para atualizações graduais.

**Alternativas**: líder com reserva (primeira versão; só tolerava falhas, sem dividir o trabalho); partições por hash (exige redistribuir quando uma réplica entra ou sai).

## C7. Seleção e desacoplamento

**Decisão**: a interface `EstrategiaOutbox` tem duas implementações, `OutboxSchedule` e `OutboxCdc`. `ConfiguracaoOutbox` cria somente a que `OUTBOX_TYPE` indicar.

**Justificativa**: o modo inativo não abre conexão nem exige credencial. `OUTBOX_TYPE` é a única chave; um perfil do Spring para o mesmo fim permitiria configurações contraditórias.

## C8. Credencial

**Decisão**: usuário `outbox_cdc`, com `REPLICATION` e sem acesso às tabelas. O `outbox_relay` não muda.

**Risco aceito**: no PostgreSQL, `REPLICATION` vale para o servidor inteiro: quem tiver essa senha pode ler outras mudanças pelo log. Por isso a credencial é separada e só deve ser entregue a ambientes em modo CDC. A conexão precisa ser direta: PgBouncer e RDS Proxy não repassam a replicação (`OUTBOX_CDC_DB_URL`). No Amazon RDS, usar `rds.logical_replication=1` e o papel `rds_replication`.

## C9. Um heartbeat por ciclo

**Decisão**: a tabela `controle_heartbeat` (migration `V6`) guarda o último envio. Cada instância tenta a cada 5 s, e um `UPDATE` condicional deixa só uma enviar a cada 15 s. Se o RabbitMQ falhar, a marca é desfeita e outra instância pode tentar.

**Justificativa**: sem isso, as mensagens de controle cresceriam com o número de réplicas. Relógios diferentes não afetam o resultado, pois vale o do banco.

## C10. Conexão rompida em silêncio

**Decisão**: `wal_sender_timeout=30s` na conexão do CDC e, a cada 5 s, conferir por outra conexão se o slot ainda existe. Se não existir, abortar e reconectar.

**Justificativa**: uma conexão rompida sem aviso parece apenas ociosa, e o serviço continuaria se dizendo pronto.

## C11. Evento de tipo desconhecido

**Decisão**: marcar como `FAILED`, registrar o id e seguir. A métrica `outbox_falhos` indica que há correção manual a fazer: após corrigir, voltar o evento para `PENDING`.

**Justificativa**: antes, o erro desfazia o lote inteiro a cada tentativa. A falta aparece ao usuário, porque o relatório da empresa fica `INCOMPLETO`.

## Quando usar cada modo

Resultados, recomendações, riscos e lista de ativação em produção: [docs/decisoes/outbox-cdc.md](../../docs/decisoes/outbox-cdc.md).
