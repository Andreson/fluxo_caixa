# Controle de Fluxo de Caixa Diário

Projeto de modernização de um sistema legado de fluxo de caixa. Um comerciante registra entradas e saídas ao longo do dia e consulta o saldo diário consolidado. **O registro continua funcionando mesmo com os relatórios e a consolidação fora do ar.**

O sistema roda por completo na máquina local, em Docker Compose ou Kubernetes (`kind`), e tem um ambiente de homologação na AWS, em ECS Fargate.

- [Sistema legado](#sistema-legado-as-is)
- [Arquitetura de transição](#arquitetura-de-transição)
- [O que o sistema faz](#o-que-o-sistema-faz)
- [Como executar](#como-executar)
- [Arquitetura](#arquitetura)
- [Decisões principais](#decisões-principais)
- [Resultados medidos](#resultados-medidos)
- [Segurança](#segurança)
- [Testes](#testes)
- [Operação](#operação)
- [Contratos das APIs](#contratos-das-apis)
- [Implantação e custos na AWS](#implantação-e-custos-na-aws)
- [Limites e evolução](#limites-e-evolução)

## Sistema legado (As Is)

O legado é um **monolito em Java, com Spring e telas em JSF**. Telas, lançamentos, relatórios e cadastros rodam no mesmo processo, em uma única máquina EC2, e usam um único banco PostgreSQL, sem réplica, cache ou fila.

![Diagrama C4 do sistema legado: a camada web chama os módulos de relatórios, lançamentos e gerenciamento, que usam o mesmo pool de conexões e o mesmo PostgreSQL; os relatórios são gravados em um volume EBS](./assets/Arq_As%20Is.png)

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

![Diagrama da transição: o API Gateway recebe os acessos e os divide entre o monolito legado, com o seu banco, e os quatro serviços novos, que usam RabbitMQ, MongoDB, Redis e S3](./assets/Fluxo%20Caixa%20As%20Is-transitoria.drawio.png)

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

## O que o sistema faz

![Tela de relatórios: saldo do dia, totais do período, gráfico de entradas e saídas e tabela por dia](docs/imagens/relatorios.png)

| Perfil | Pode |
| :--- | :--- |
| **Operador** | Registrar entradas e saídas (inclusive de até 7 dias atrás), ver os lançamentos recentes e manter categorias |
| **Gerente** | O mesmo, e também estornar, consultar o saldo diário com filtros, exportar em CSV ou PDF e cadastrar, desabilitar e reabilitar usuários da própria empresa |

O saldo mostra até que horário está atualizado e avisa quando ainda falta algum lançamento, em vez de exibir um valor incompleto como se fosse final.

## Como executar

Exige **Docker**, com cerca de 4 GB de memória, e **OpenSSL**. Java 25, Maven e Node.js só são necessários para desenvolver.

```bash
infra/scripts/preparar-ambiente.sh      # uma vez: gera senhas locais e certificados
docker compose -f infra/docker-compose.yml --profile apps up -d --build --wait
```

Abra **https://localhost:5173**. O navegador avisa sobre o certificado, que é gerado na sua máquina.

| Usuário | Senha | Perfil |
| :--- | :--- | :--- |
| `operador.a` | `operador.a-dev` | Operador da empresa A |
| `gerente.a` | `gerente.a-dev` | Gerente da empresa A |
| `operador.b` | `operador.b-dev` | Operador da empresa B |
| `gerente.b` | `gerente.b-dev` | Gerente da empresa B |

São usuários de teste, que não devem existir em produção. Para atualizar uma instalação criada antes da gestão de usuários, repita os dois comandos e rode `infra/scripts/atualizar-realm.sh`, que mantém usuários e senhas.

Outras formas de executar:

| Objetivo | Como |
| :--- | :--- |
| Desenvolver, com os serviços fora de contêiner | `docker compose -f infra/docker-compose.yml up -d --wait`, depois `infra/scripts/run-backend.sh` e `npm --prefix frontend run dev` |
| Kubernetes local com `kind` | `infra/scripts/k8s-local.sh` ([detalhes](infra/k8s/README.md)) |
| Deploy em minikube pelo GitHub Actions | Botão no repositório de deploy ([passo a passo](infra/deploy/README.md)) |
| Outbox por CDC | Acrescentar `OUTBOX_TYPE=CDC` antes do comando do Compose ou do `run-backend.sh` |
| Relatórios sem cache | Acrescentar `CACHE_HABILITADO=false` antes do comando do Compose |

Compose, serviços fora de contêiner e `kind` usam as mesmas portas: execute um de cada vez.

## Arquitetura

A escrita e a leitura são separadas (CQRS), cada uma com o seu banco. O único caminho entre elas é uma fila.

```mermaid
flowchart LR
    U([Operador e Gerente]) --> W[Frontend<br/>React]
    subgraph Escrita
        C[core-api] -->|mesma transação| P[(PostgreSQL<br/>lançamento + outbox)]
        P --> R[producer-outbox-relay]
    end
    subgraph Leitura
        K[consumer-consolidation-data] -->|uma transação| M[(MongoDB<br/>saldos prontos)]
        M --> A[reports-api]
        A <--> D[(Redis)]
        A --> S[(S3 / MinIO<br/>CSV e PDF)]
    end
    W -->|registra| C
    W -->|consulta| A
    W -->|baixa o PDF| S
    W -->|login| I[Keycloak]
    C -->|gere usuários| I
    R --> Q[[RabbitMQ]] --> K
```

| Serviço | Responsabilidade |
| :--- | :--- |
| `core-api` | Lançamentos, estornos, categorias e gestão de usuários. O registro de lançamentos depende só do PostgreSQL e das chaves do provedor de identidade |
| `producer-outbox-relay` | Publica na fila os eventos gravados com o lançamento |
| `consumer-consolidation-data` | Calcula os saldos e grava as projeções |
| `reports-api` | Saldo diário, filtros e exportação em CSV e PDF |

Diagramas em C4 e modelos de dados: [contexto](docs/diagrams/data/c1-contexto.svg), [contêineres](docs/diagrams/data/c2-containers.svg), [implantação na AWS](docs/diagrams/data/implantacao-homologacao.svg), [PostgreSQL](docs/diagrams/data/dados-postgres-mvp.svg) e [MongoDB](docs/diagrams/data/dados-mongodb-mvp.svg).

### Domínios

| Domínio | Tipo | Onde |
| :--- | :--- | :--- |
| Lançamentos | Principal | `core-api`, `producer-outbox-relay` |
| Consolidação e relatórios | Principal | `consumer-consolidation-data`, `reports-api` |
| Comerciante e classificação | Suporte | Módulo da `core-api` |
| Identidade e acesso | Genérico | Keycloak; Cognito no desenho de produção |

## Decisões principais

| Decisão | Motivo | O que se aceita em troca |
| :--- | :--- | :--- |
| **Outbox transacional**: lançamento e evento gravados juntos | Um lançamento confirmado nunca deixa de gerar evento | Um serviço a mais e atraso de cerca de 1 s |
| **Bancos separados** para escrita e leitura | Uma consulta pesada ou a queda de um lado não atinge o outro | O saldo não é imediato: meta de até 60 s em 95% dos casos |
| **Sequência por empresa** | Permite detectar eventos que faltam e avisar que o saldo está incompleto | Registros simultâneos da mesma empresa esperam em fila |
| **Consolidação sem depender da ordem** | Várias instâncias processam em paralelo; repetições são ignoradas | Regras de cálculo mais cuidadosas |
| **Lançamento nunca é apagado** | O estorno cria um lançamento inverso e preserva o histórico | O banco só cresce |
| **Cache de 10 s**, que pode ser desligado | Alivia o banco de leitura sem esconder mudanças por muito tempo | Mais um serviço para manter |
| **RabbitMQ**, sem Kafka | O volume é modesto e a fila de falhas é nativa | A fila não guarda o histórico; os eventos ficam no outbox |

Todas as decisões, com as alternativas avaliadas, estão em [research.md](specs/001-fluxo-caixa-diario/research.md). A comparação entre os modos do outbox está em [outbox-cdc.md](docs/decisoes/outbox-cdc.md).

## Resultados medidos

Em 2026-12-31, no cluster `kind` local (2 CPUs e 4 GB no Docker), com uma instância de cada API.

| Requisito | Meta | Resultado |
| :--- | :--- | :--- |
| 50 consultas por segundo, por 10 min | Até 5% de falhas | 30.000 consultas, nenhuma falha |
| Valores errados nas consultas | Nenhum | Nenhum; cada resposta foi comparada ao PostgreSQL |
| Tempo de resposta das consultas (95%) | 400 ms | 10 ms |
| O mesmo, sem cache e com o Redis parado | 500 ms | 9 ms, também sem falhas |
| 20 registros simultâneos na mesma empresa | 100% confirmados | 100%; 95% em até 243 ms |
| 30 min sem consolidação e relatórios | 100% confirmados e diferença de R$ 0,00 em até 15 min | 3.601 de 3.601 confirmados; diferença de R$ 0,00 em 55 s |

São números de uma máquina de desenvolvimento: comprovam o comportamento, não a capacidade em produção. Validações completas: [MVP, com 13 cenários](docs/validacao-mvp.md), [exportação em PDF](docs/validacao-exportacao-pdf.md) e [gestão de usuários](docs/validacao-gestao-usuarios.md).

## Segurança

- **Autenticação:** as chamadas de negócio exigem token JWT assinado (somente RS256), com emissor, audiência e validade conferidos. O login usa Authorization Code com PKCE.
- **Isolamento:** a empresa vem sempre do token, nunca da requisição. O perfil é verificado no servidor.
- **TLS 1.2 ou superior** em todas as chamadas às APIs, também entre o balanceador e os serviços.
- **Dados financeiros:** valores e descrições não vão para os logs, e as respostas proíbem cache HTTP. O navegador mantém o token só na memória.
- **Usuários:** um usuário desabilitado perde o acesso em até 5 minutos. A senha provisória aparece uma só vez e vale 72 horas.
- **Arquivos exportados:** ficam disponíveis por 15 minutos. O CSV exige login; o PDF usa um link temporário, que nunca vai para os logs.
- **Repetição segura:** cada registro leva uma chave única; reenviar não duplica o lançamento.
- **Menor privilégio:** cada serviço tem seu usuário de banco. Os contêineres das aplicações rodam sem root e com disco somente leitura.
- **Segredos:** gerados localmente em `infra/.env` e fora do Git.

## Testes

```bash
mvn -f backend/pom.xml verify                     # unitários, integração (Testcontainers) e cobertura mínima de 80%
npm --prefix frontend ci && npm --prefix frontend test
PW_CHANNEL=chrome npm --prefix frontend run e2e   # navegador e acessibilidade; exige o sistema no ar
python3 infra/scripts/test_k8s.py                 # manifestos Kubernetes
```

Carga e falha exigem **k6** e o sistema no ar. Os lançamentos criados não podem ser apagados.

```bash
k6 run --no-usage-report infra/k6/load-test-transactions.js
infra/scripts/conferir_saldos.py --esperado gerente.a > /tmp/esperado.json
k6 run --no-usage-report -e ESPERADO=/tmp/esperado.json infra/k6/load-test-reports.js
infra/scripts/teste-isolamento.sh                 # 10 min com a leitura parada; acrescente 30 para repetir a medição acima
```

## Operação

| Situação | O que usar |
| :--- | :--- |
| Lançamentos que falharam 5 vezes (DLQ) | `infra/scripts/reprocessar-dlq.sh`; sem `--confirmar`, só mostra o que há |
| Saldos do MongoDB perdidos ou incorretos | `infra/scripts/reconstruir-projecoes.sh --confirmar`, que os refaz a partir do PostgreSQL |
| Conferir saldos contra os lançamentos | `infra/scripts/conferir_saldos.py` |
| Procurar dados financeiros nos logs | `infra/scripts/verificar-logs.sh` |
| Conferir o vencimento do link do PDF | `infra/scripts/teste_link_pdf.py`, em até 3 minutos |
| Alertas para o Prometheus | [infra/observabilidade/alertas.yml](infra/observabilidade/alertas.yml) |

Os scripts valem para o ambiente local, no `kind` ou no Compose.

Na homologação, um coletor OpenTelemetry envia as métricas ao CloudWatch e os rastros ao X-Ray, com painéis e alarmes ([observabilidade](docs/observabilidade.md)). O que fazer em cada alarme está nos [procedimentos](docs/runbooks/observabilidade.md).

## Contratos das APIs

| API | Contrato | Swagger UI (indisponível no `kind`) |
| :--- | :--- | :--- |
| `core-api` | [swagger.yaml](docs/openapi/core-api/swagger.yaml) | https://localhost:8443/api/core/swagger-ui/index.html |
| `reports-api` | [swagger.yaml](docs/openapi/reports-api/swagger.yaml) | https://localhost:8444/api/reports/swagger-ui/index.html |

Os arquivos são gerados a partir do código. Depois de mudar um endpoint:

```bash
mvn -f backend/pom.xml verify -Popenapi
```

Coleção para testes manuais: [docs/postman](docs/postman).

## Implantação e custos na AWS

**Homologação, no ar desde 2026-12-31:** as cinco aplicações rodam em ECS Fargate, em Ohio (`us-east-2`), com duas instâncias cada, atrás de um balanceador com WAF. PostgreSQL, MongoDB, RabbitMQ, Redis e Keycloak também estão em contêineres, e as exportações vão para o S3. Cada push na `main` implanta as aplicações depois que o CI passa ([como funciona](infra/ecs/GITHUB.md)).

![Implantação da homologação: balanceador com WAF, cinco aplicações e serviços de apoio em ECS Fargate, com EFS, S3, CloudWatch e X-Ray](docs/diagrams/data/implantacao-homologacao.svg)

- **Deploy:** cada contêiner tem o próprio workflow. O `UmbrellaApiDeploy`, acionado pelo botão, reimplanta os quatro serviços Java de uma vez.
- **Infraestrutura:** criada por Terraform, também pelo GitHub Actions e com aprovação ([guia](docs/terraform-actions.md)).
- **Consulta aos bancos:** por uma ponte sem endereço público ([infra/bastionhost](infra/bastionhost/README.md)).

**Produção, só desenhada e estimada:** usa EKS para os serviços, RDS PostgreSQL Multi-AZ, DocumentDB ou MongoDB Atlas, Amazon MQ, ElastiCache, S3, Cognito e ALB com WAF. O modelo dos manifestos está em [infra/k8s/overlays/aws](infra/k8s/overlays/aws/kustomization.yaml).

A estimativa mensal abaixo é desse desenho e ainda usa os preços de São Paulo, com preços sob demanda e sem impostos:

| Combinação | Homologação | Produção inicial | Crescimento |
| :--- | ---: | ---: | ---: |
| **EKS + RDS + Redis (desenho atual)** | US$ 654 | **US$ 1.218** | US$ 3.026 |
| Fargate + RDS + Redis | US$ 506 | US$ 1.079 | US$ 3.000 |
| Fargate + Aurora, sem cache | US$ 497 | US$ 1.051 | US$ 3.236 |
| Fargate + RDS, sem cache | US$ 484 | US$ 1.035 | US$ 2.911 |

"Produção inicial" supõe 10 empresas com 1.000 lançamentos por dia cada; "Crescimento", 100 empresas. Tamanhos, hipóteses e comparação: [custos-aws.md](docs/decisoes/custos-aws.md).

## Limites e evolução

- **Segundo MVP:** criptografia do corpo do lançamento (JWE), além do TLS.
- **Especificado, ainda não feito:** perfil do usuário, com foto ([spec 004](specs/004-perfil-usuario/spec.md)).
- **Pronto no Terraform, mas não criado:** API Gateway, Cognito e o bucket das fotos de perfil.
- **Não testado:** o EKS e os serviços gerenciados da AWS (RDS, DocumentDB, Amazon MQ e ElastiCache), inclusive o DocumentDB com as transações do projeto.
- **Escala do relay:** hoje por CPU; o alvo é escalar pelos eventos pendentes, com KEDA.
- **Fora do escopo:** cadastro de comerciantes pela tela, contas bancárias, lançamentos previstos e histórico analítico.

## Estrutura do repositório

| Pasta | Conteúdo |
| :--- | :--- |
| `backend/` | Os quatro serviços Java |
| `frontend/` | Interface web |
| `infra/` | Compose, Kubernetes, ECS e Terraform, testes de carga e scripts |
| `docs/` | Contratos, diagramas, decisões, validações e operação |
| `specs/` | Requisitos, plano e tarefas de cada funcionalidade |

A visão do produto e a arquitetura estão no [PRD.md](PRD.md); os requisitos detalhados, na [spec](specs/001-fluxo-caixa-diario/spec.md).
