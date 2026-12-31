# Outbox: resultados e recomendações de uso do CDC

**Medições**: 2026-12-31 · **Decisões de projeto**: [research da spec 002](../../specs/002-outbox-cdc-schedule/research.md) · **Como alternar**: [quickstart](../../specs/002-outbox-cdc-schedule/quickstart.md)

## Recomendação

**Manter `OUTBOX_TYPE=SCHEDULE` como padrão.** Ele publica em cerca de 1 s, o limite do projeto é 60 s e não exige nada do banco. O CDC é uma opção pronta para quando houver necessidade medida.

| Situação | Modo |
| :-- | :-- |
| Volume atual (hipótese de 1.000 lançamentos por dia por empresa) | `SCHEDULE` |
| Banco sem `wal_level=logical`, ou acessível só por pooler | `SCHEDULE` |
| Mais de 5 réplicas do relay | `SCHEDULE` |
| Publicação quase imediata exigida | `CDC` |
| Reduzir as consultas periódicas ao banco | `CDC` |

## Resultados

### Tempo entre a gravação e a publicação

Ambiente local completo, durante a coleção do Postman. São só 6 eventos por execução: indica a ordem de grandeza.

| Modo | Instâncias | p95 |
| :-- | --: | --: |
| SCHEDULE | 1 | 963 ms |
| CDC | 1 | 41 ms |
| CDC | 2 | 49 ms |

O teste automatizado `OutboxCdcIT` exige p95 menor que 500 ms, em 100 eventos, até a chegada à fila.

### Vazão

6.000 eventos por medição, com processos separados e PostgreSQL e RabbitMQ em contêineres (`VariasInstanciasIT`).

| Modo | Execução | 1 instância | 3 instâncias | Ganho |
| :-- | --: | --: | --: | --: |
| SCHEDULE | 1 | 2.502/s | 4.373/s | 1,7x |
| SCHEDULE | 2 | 2.375/s | 4.542/s | 1,9x |
| CDC | 1 | 4.230/s | 8.970/s | 2,1x |
| CDC | 2 | 5.094/s | 7.428/s | 1,5x |

- Três instâncias não triplicam a vazão: elas disputam a mesma máquina, o mesmo banco e o mesmo RabbitMQ.
- No SCHEDULE, o tempo inclui a espera de até 1 s pelo próximo ciclo, o que pesa em um lote curto.
- Os números servem para comparar os modos, não como meta de produção.

### Garantias verificadas

| Cenário | Resultado | Modos |
| :-- | :-- | :-- |
| 1.000 eventos com parada do serviço e do RabbitMQ | Nenhuma perda | ambos |
| Três processos, com a queda de um durante a carga | Nenhuma perda; todos publicam | ambos |
| Troca de modo com eventos pendentes, nos dois sentidos | Nenhuma perda nem repetição | ambos |
| Evento de tipo desconhecido no meio do lote | Só ele fica `FAILED` | ambos |
| Conexão derrubada ou rompida em silêncio | Reconecta sozinho | CDC |
| Serviço parado | O PostgreSQL não retém histórico | CDC |
| Saldo após a coleção do Postman | PostgreSQL e MongoDB iguais | ambos |

### Ainda não medido

- Parada de 30 minutos (SC-005 da spec 002).
- Capacidade do `consumer-consolidation-data`, que pode ser o limite antes do relay.
- Aumento do volume de log do PostgreSQL com `wal_level=logical`.
- Comportamento em Kubernetes e no Amazon RDS.

## Riscos do CDC e o que fazer

| Risco | Proteção existente | Recomendação |
| :-- | :-- | :-- |
| Disco cheio por histórico retido | Slot temporário; limite de 1 GB no ambiente local | Configurar `max_slot_wal_keep_size` em cada ambiente |
| Senha com alcance no servidor inteiro (`REPLICATION`) | Usuário próprio, sem acesso às tabelas | Guardar em cofre, trocar periodicamente, restringir por rede e só criar onde houver CDC |
| Transação longa atrasa o início da leitura e retém log | Busca de segurança a cada 10 s | Limitar a duração das transações e alertar sobre as demoradas |
| Mais carga no banco: o log é decodificado uma vez por réplica | Nenhuma | Até 5 réplicas; medir antes de ativar |
| Pooler no caminho | `OUTBOX_CDC_DB_URL` | Apontar direto para o PostgreSQL |
| Publicação `outbox_cdc` alterada ou removida | Serviço fica não pronto e publica pela busca de segurança | Alterar só por migration |
| Evento `FAILED` | Métrica `outbox_falhos`; relatório `INCOMPLETO` | Corrigir a causa e voltar o evento para `PENDING` |
| Crescimento de `outbox_event` (nos dois modos) | Nenhuma | Arquivar os publicados antigos sem impedir a reconstrução das projeções |

## Antes de ativar em produção

1. Executar a parada de 30 minutos do relay (SC-005 da spec 002) e o teste de carga do registro (T118 da spec 001).
2. Ativar `wal_level=logical` em janela de manutenção, pois exige reiniciar o banco. No Amazon RDS: `rds.logical_replication=1` e papel `rds_replication`.
3. Reservar um slot e um `wal_sender` por réplica, em dobro para atualizações graduais.
4. Criar os alertas (T121): `outbox_pendentes` crescendo, `outbox_falhos` acima de zero, `outbox_cdc_retido_bytes` perto do limite e serviço não pronto.
5. Ativar com `OUTBOX_TYPE=CDC` e acompanhar. Para reverter, voltar a `SCHEDULE` e reiniciar; nada precisa ser limpo no banco.
