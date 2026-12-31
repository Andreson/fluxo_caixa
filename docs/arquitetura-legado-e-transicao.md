# Do sistema legado à nova arquitetura

Esta página mostra como era o sistema antigo (*As Is*), por que ele foi substituído e como as funções passam aos poucos para o sistema novo. A arquitetura final está no [README](../README.md#arquitetura).

- [Sistema legado](#sistema-legado-as-is)
- [Arquitetura de transição](#arquitetura-de-transição)

## Sistema legado (As Is)

O legado é um **monolito em Java, com Spring e telas em JSF**. Telas, lançamentos, relatórios e cadastros rodam no mesmo processo, em uma única máquina EC2, e usam um único banco PostgreSQL, sem réplica, cache ou fila.

![Diagrama C4 do sistema legado: a camada web chama os módulos de relatórios, lançamentos e gerenciamento, que usam o mesmo pool de conexões e o mesmo PostgreSQL; os relatórios são gravados em um volume EBS](../assets/Arq_As%20Is.png)

| Parte | O que faz | Problema |
| :--- | :--- | :--- |
| **Camada web** | Atende as telas do caixa e dos relatórios | Um pico nos relatórios deixa o caixa lento |
| **Lançamentos** | Grava créditos e débitos; permite alterar valores e apagar registros | Perde o histórico e pode duplicar um lançamento reenviado |
| **Relatórios** | Soma todos os lançamentos a cada consulta e gera o arquivo na mesma requisição | Consultas pesadas disputam o banco com o registro; períodos longos estouram o tempo |
| **Gerenciamento** | Cadastra contas, categorias e meios de pagamento | Usa as mesmas tabelas dos lançamentos; mudar um afeta o outro |
| **Pool e banco únicos** | Atendem leitura e escrita | São um ponto único de falha: se as conexões acabam, nada funciona |
| **Volume EBS** | Guarda os relatórios gerados | O arquivo fica preso a uma máquina, o que impede usar várias |

**O principal problema:** a falha ou a lentidão dos relatórios interrompe o registro de lançamentos.

### Como a nova arquitetura resolve

| No legado | No sistema novo |
| :--- | :--- |
| Relatório derruba o registro | Quatro serviços separados, ligados por fila (RabbitMQ) |
| Saldo somado a cada consulta | Saldos já calculados no MongoDB, com cache no Redis |
| Lançamento alterado ou apagado | Lançamento preservado; a correção é feita por estorno |
| Lançamento duplicado no reenvio | Chave única por registro (`Idempotency-Key`) |
| Uma só máquina | Várias instâncias de cada serviço |
| Arquivo gerado na requisição e salvo em disco | Exportação em segundo plano, com o arquivo no S3 |

## Arquitetura de transição

A troca usa o padrão **Strangler Fig**: o sistema novo cresce ao redor do antigo e assume uma função por vez, até o legado poder ser desligado. Os dois convivem durante a migração, sem uma virada única.

![Diagrama da transição: o API Gateway recebe os acessos e os divide entre o monolito legado, com o seu banco, e os quatro serviços novos, que usam RabbitMQ, MongoDB, Redis e S3](../assets/Fluxo%20Caixa%20As%20Is-transitoria.drawio.png)

- **Fachada única:** o usuário acessa sempre o mesmo endereço. O API Gateway decide, pelo caminho ou por percentual de acessos, se quem responde é o legado ou o sistema novo.
- **Login único:** o provedor de identidade emite os tokens usados durante a convivência.
- **Legado em desligamento:** continua com o próprio banco e só com as funções ainda não migradas.
- **Sistema novo:** recebe cada função já migrada.

### O que migra em cada fase

| Fase | Vai para o sistema novo | Continua no legado | Pode avançar quando |
| :--- | :--- | :--- | :--- |
| **1. Convivência** | Novos lançamentos e estornos (`core-api`), começando por poucas empresas | Relatórios, histórico e gestão dos cadastros | Os lançamentos novos chegam aos dois lados sem diferença |
| **2. Relatórios** | Saldo diário e exportações (`reports-api`), após a carga do histórico | Gestão dos cadastros e consulta ao histórico | Os saldos dos dois sistemas são iguais na data do corte |
| **3. Desligamento** | Cadastros e o histórico restante | Nada; fica uma cópia para auditoria | — |

Categorias e meios de pagamento precisam ser copiados antes da fase 1, porque a `core-api` os exige em cada lançamento.

### Como voltar atrás

- **Relatórios:** basta o gateway enviar os acessos de volta ao legado.
- **Lançamentos:** também é preciso que o banco legado tenha os lançamentos novos. Por isso a fase 1 começa com poucas empresas.

### Diferenças entre o diagrama e o sistema implementado

O diagrama mostra a ideia da transição. Nestes pontos, vale o que foi implementado:

| No diagrama | No sistema |
| :--- | :--- |
| `core-api` e `producer-outbox-relay` ligados ao MongoDB | Os dois usam um PostgreSQL próprio, que não aparece no desenho; o MongoDB é só da leitura |
| `consumer-consolidation-data` ligado ao banco legado | Representa a sincronização temporária durante a convivência. Não existe hoje: o serviço só acessa o MongoDB, e a sincronização deve ficar em um componente separado e descartável |
| Exportação em XLSX | CSV e PDF |

**Situação:** a transição é uma proposta. O gateway com as duas rotas, a sincronização com o legado e a carga do histórico não fazem parte do MVP.
