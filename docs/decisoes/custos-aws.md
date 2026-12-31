# Estimativa de custos na AWS

**Recomendação: começar com a "Produção inicial", cerca de US$ 1.218 por mês** (US$ 14.619 por ano), na região de São Paulo (`sa-east-1`).

> **Os valores são de São Paulo e ainda não foram refeitos para Ohio (`us-east-2`),** a região que `infra/` passou a usar em 2026-12-31.

É uma estimativa de projeto, não um orçamento. A homologação que está no ar usa Fargate com os bancos em contêineres (`infra/ecs/conteineres`), arranjo que **não está nas tabelas abaixo**; o custo real dela ainda não foi medido.

| Serviço | Homologação | US$ | **Produção inicial** | US$ | Crescimento | US$ |
| :--- | :--- | ---: | :--- | ---: | :--- | ---: |
| EKS (plano de controle) | 1 cluster | 73 | 1 cluster | 73 | 1 cluster | 73 |
| Nós do EKS, com disco de 30 GB | 2 × t4g.large | 166 | 3 × t4g.large | 248 | 6 × m7g.large | 597 |
| RDS PostgreSQL | db.t4g.medium, uma zona, 20 GB | 104 | db.t4g.medium Multi-AZ, 50 GB | 223 | db.m7g.large Multi-AZ, 200 GB | 410 |
| DocumentDB | 1 × db.t4g.medium | 118 | 2 × db.t4g.medium | 244 | 2 × db.r6g.large | 958 |
| Amazon MQ (RabbitMQ) | mq.t3.micro | 36 | 1 × mq.m7g.medium | 163 | 3 × mq.m7g.medium | 488 |
| ElastiCache (Redis) | 1 × cache.t4g.micro | 22 | 2 × cache.t4g.micro | 44 | 2 × cache.t4g.small | 89 |
| ALB e WAF | 1 LCU, 1 mi de requisições | 41 | 1 LCU, 5 mi de requisições | 44 | 3 LCU, 50 mi de requisições | 87 |
| NAT e IPs públicos | 1 NAT, 3 IPs, 20 GB | 81 | 2 NAT, 4 IPs, 50 GB | 155 | 3 NAT, 6 IPs, 200 GB | 244 |
| CloudWatch | 5 GB de logs | 8 | 10 GB de logs, 30 métricas, 10 alarmes | 20 | 60 GB de logs, 50 métricas, 20 alarmes | 74 |
| Secrets Manager e ECR | 10 segredos, 5 GB | 4 | 10 segredos, 5 GB | 4 | 10 segredos, 10 GB | 5 |
| **Total por mês** | | **654** | | **1.218** | | **3.026** |

Preços sob demanda da lista pública da AWS, consultados em 2026-12-31, com 730 horas por mês. As linhas são arredondadas; o total soma os valores exatos.

## Hipóteses

| Item | Produção inicial | Crescimento |
| :--- | :--- | :--- |
| Volume | 10 empresas, 1.000 lançamentos por dia cada | 100 empresas, 1.000 por dia cada |
| Banco de escrita | cerca de 0,6 GB por mês | cerca de 6 GB por mês |
| Banco de leitura | cerca de 0,4 GB por mês | cerca de 4 GB por mês |

- O volume por empresa é o do plano; o número de empresas (10 e 100) é uma hipótese de dimensionamento adotada em 2026-12-31, pois o PRD não informa.
- O crescimento dos bancos vem do ambiente local: cerca de 2 KB por lançamento no PostgreSQL, com o outbox, e 1,2 KB no MongoDB.
- Leituras em disco do DocumentDB, requisições e logs são suposições: 50 milhões, 5 milhões e 10 GB por mês na produção inicial.
- 50 consultas por segundo é o pico, não a média.

## Por que estes tamanhos

- **EKS, 3 nós pequenos:** as réplicas mínimas reservam 1,7 vCPU e 4,6 GB. Três nós (6 vCPU, 24 GB) ficam em zonas distintas e suportam a perda de um. O máximo do HPA não cabe neles: é preciso um escalador de nós, e o custo sobe durante os picos.
- **RDS Multi-AZ:** é a fonte da verdade, e perder um lançamento confirmado não é aceitável. A classe `t4g` tem CPU limitada por créditos; mude para `m7g` se o saldo de créditos cair de forma contínua.
- **RabbitMQ na homologação:** o `mq.t3.micro` da tabela saiu de suporte em outubro de 2026 e não roda o RabbitMQ 4. `infra/ecs/dados` usa `mq.m7g.medium`, que soma cerca de US$ 127 por mês à homologação.
- **RabbitMQ com um nó:** se ele parar, os eventos esperam no outbox e o registro continua; só o relatório atrasa. O cluster de três nós custa mais US$ 318 por mês e passa a valer quando esse atraso não for aceitável.
- **DocumentDB com duas instâncias:** a segunda assume se a primeira falhar.

## Alternativa: ECS com Fargate no lugar do EKS

O Fargate troca o cluster e os nós por cobrança por tarefa. Bancos, RabbitMQ, Redis, ALB, NAT e os demais itens custam o mesmo. Valores em US$ por mês:

| Cenário | EKS: cluster e nós | Fargate: tarefas | Total com EKS | Total com Fargate | Diferença |
| :--- | ---: | ---: | ---: | ---: | ---: |
| Homologação | 239 | 91 (1,75 vCPU, 4,5 GB) | 654 | **506** | -147 (-23%) |
| Produção inicial | 321 | 183 (3,5 vCPU, 9 GB) | 1.218 | **1.079** | -139 (-11%) |
| Crescimento | 670 | 645 (13 vCPU, 26 GB) | 3.026 | **3.000** | -25 (-1%) |

- Tarefas ARM da produção inicial, duas de cada: `core-api` e `reports-api` com 0,5 vCPU e 1 GB; relay e consolidação com 0,25 vCPU e 1 GB; frontend com 0,25 vCPU e 0,5 GB. Na homologação, uma de cada.
- O tamanho vem do teste local de 50 consultas por segundo: a `reports-api` usou cerca de 5% de um núcleo e nenhum serviço passou de 415 MB. O processador da AWS é diferente; repita a medição lá.
- No crescimento, a média de tarefas é suposição: 4 da `core-api`, 5 da `reports-api`, 3 do relay, 4 da consolidação e 2 do frontend.

**Por que a vantagem diminui:** o Fargate não cobra cluster nem folga dos nós, o que pesa quando o sistema é pequeno. Já a capacidade usada por completo custa mais: 2 vCPU e 8 GB saem por US$ 117 no Fargate e US$ 100 em um nó `m7g.large` com disco.

| Critério | EKS | ECS com Fargate |
| :--- | :--- | :--- |
| Operação | Atualizar cluster, nós e complementos | Sem nós para manter |
| Picos | Exige escalador de nós | Cada tarefa sobe sozinha, sem depender de nós |
| Partida do Java | Pode usar CPU livre do nó | Limitada à CPU da tarefa; com 0,25 vCPU, tende a ser mais lenta |
| Escala do relay por pendentes | KEDA | Métrica própria no CloudWatch |
| Portabilidade | Mesmos manifestos no `kind` e em outras nuvens | Só na AWS |
| Situação no projeto | Manifestos prontos e testados no `kind` | Terraform, manifestos e script em uso na homologação (`infra/ecs`), com bancos em contêineres |

**Recomendação:** manter o EKS como arquitetura de referência atual, porque o PRD prevê Kubernetes e os manifestos estão prontos. Para uma produção real só com este sistema e sem equipe de Kubernetes, o Fargate é a melhor escolha inicial. As imagens são as mesmas, então a troca não exige mudar o código Java.

## Alternativa: Fargate, Aurora e sem cache

Total em US$ por mês; entre parênteses, a diferença para a referência:

| Combinação | Homologação | Produção inicial | Crescimento |
| :--- | ---: | ---: | ---: |
| 1. EKS + RDS + Redis (referência) | 654 | 1.218 | 3.026 |
| 2. Fargate + RDS + Redis | 506 (−23%) | 1.079 (−11%) | 3.000 (−1%) |
| 3. Fargate + Aurora + Redis | 519 (−21%) | 1.095 (−10%) | 3.325 (+10%) |
| 4. **Fargate + Aurora, sem cache** | 497 (−24%) | 1.051 (−14%) | 3.236 (+7%) |
| 5. Fargate + RDS, sem cache | 484 (−26%) | 1.035 (−15%) | 2.911 (−4%) |

Quanto cada troca muda, em US$ por mês:

| Troca | Homologação | Produção inicial | Crescimento |
| :--- | ---: | ---: | ---: |
| EKS → Fargate | −147 | −139 | −25 |
| RDS → Aurora | +12 | +16 | +324 |
| Retirar o Redis | −22 | −44 | −89 |
| **Resultado** | −157 | −167 | +210 |

**Portes do Aurora PostgreSQL** (padrão, com cobrança por leitura e gravação em disco)

| Cenário | RDS | US$ | Aurora | US$ |
| :--- | :--- | ---: | :--- | ---: |
| Homologação | db.t4g.medium, uma zona | 104 | 1 × db.t4g.medium | 117 |
| Produção inicial | db.t4g.medium Multi-AZ | 223 | 2 × db.t4g.medium | 238 |
| Crescimento | db.m7g.large Multi-AZ | 410 | 2 × db.r7g.large | 735 |

- **Operações de disco** são suposição: 5, 20 e 200 milhões por mês. O armazenamento é o mesmo do RDS.
- **Classe `t4g` no Aurora:** a AWS a recomenda só para desenvolvimento e testes. Com `db.r7g.large`, a produção inicial paga US$ 656 de banco, US$ 433 a mais que o RDS, e o total da combinação 4 vai a US$ 1.469.
- **No crescimento, a comparação não é de máquinas iguais:** a `r7g.large` tem 16 GB e a `m7g.large`, 8 GB. O Aurora não oferece a família `m`.
- **Aurora Serverless v2:** US$ 365 por mês com duas instâncias a 1 ACU de média. Não chega a zero, porque o relay consulta o banco o tempo todo.

**O que se ganha e o que se perde**

- **Aurora:** dados replicados em três zonas, troca de instância mais rápida em falhas e réplica que também atende leituras. Aqui o ganho é pequeno: a leitura pesada já fica no banco de leitura. O modo CDC precisa ser testado nele.
- **Sem cache:** menos um serviço para manter e economia pequena. Toda consulta passa a ir ao banco de leitura, e o PRD aceita até 500 ms com ele desligado. A opção `CACHE_HABILITADO=false` desliga o cache. Medido em 2026-12-31, na máquina local e com o Redis parado: 50 consultas por segundo por 10 minutos, sem erros e com 95% das respostas em até 9 ms (10 ms com cache).

**Recomendação:** para o menor custo, a combinação 5 (Fargate + RDS, sem cache). A medição local não mostrou ganho com o cache nesse volume; repita-a na homologação antes de decidir. O Aurora se justifica quando a recuperação mais rápida ou as réplicas de leitura forem exigência.

## Não incluído

- Impostos, câmbio, suporte da AWS e descontos por compromisso de uso, que reduzem o custo de nós e bancos.
- Tráfego entre zonas e saída para a internet, S3, Route 53 e KMS: poucos dólares neste volume.
- Cognito: considerado gratuito, supondo poucos usuários por empresa. Confirme o limite gratuito do plano escolhido.
- MongoDB Atlas, a alternativa ao DocumentDB, que não foi cotado.
- Backups além da cota gratuita e equipe de operação.

## Antes de contratar

1. Validar o DocumentDB com os testes do projeto: transações e índices podem divergir do MongoDB (risco já registrado no plano).
2. Trocar as hipóteses pelo volume real e refazer a conta na calculadora da AWS.
3. Criar um alerta de orçamento na conta.
