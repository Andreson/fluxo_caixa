# Controle de Fluxo de Caixa Diário

Um comerciante registra entradas e saídas ao longo do dia e consulta o saldo diário consolidado. **O registro continua funcionando mesmo com os relatórios e a consolidação fora do ar.**

Desafio técnico de Arquiteto de Soluções. O MVP roda por completo na máquina local, em Docker Compose ou Kubernetes (`kind`); a implantação na AWS está desenhada e estimada, mas não foi executada.

- [Como executar](#como-executar)
- [Arquitetura](#arquitetura)
- [Decisões principais](#decisões-principais)
- [Resultados medidos](#resultados-medidos)
- [Segurança](#segurança)
- [Testes](#testes)
- [Contratos das APIs](#contratos-das-apis)
- [Implantação e custos na AWS](#implantação-e-custos-na-aws)
- [Transição a partir de um legado](#transição-a-partir-de-um-legado)
- [Limites e evolução](#limites-e-evolução)

![Tela de relatórios: saldo do dia, totais do período, gráfico de entradas e saídas e tabela por dia](docs/imagens/relatorios.png)

## O que o sistema faz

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

São usuários só do ambiente local. Para atualizar uma instalação criada antes da gestão de usuários, repita os dois comandos e rode `infra/scripts/atualizar-realm.sh`, que mantém usuários e senhas.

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
    R --> Q[[RabbitMQ]] --> K
```

| Serviço | Responsabilidade |
| :--- | :--- |
| `core-api` | Lançamentos, estornos e categorias. Depende só do PostgreSQL e das chaves do provedor de identidade |
| `producer-outbox-relay` | Publica na fila os eventos gravados com o lançamento |
| `consumer-consolidation-data` | Calcula os saldos e grava as projeções |
| `reports-api` | Saldo diário, filtros e exportação |

Diagramas em C4 e modelos de dados: [contexto](docs/diagrams/data/c1-contexto.svg), [contêineres](docs/diagrams/data/c2-containers.svg), [PostgreSQL](docs/diagrams/data/dados-postgres-mvp.svg) e [MongoDB](docs/diagrams/data/dados-mongodb-mvp.svg).

### Domínios

| Domínio | Tipo | Onde |
| :--- | :--- | :--- |
| Lançamentos | Principal | `core-api`, `producer-outbox-relay` |
| Consolidação e relatórios | Principal | `consumer-consolidation-data`, `reports-api` |
| Comerciante e classificação | Suporte | Módulo da `core-api` |
| Identidade e acesso | Genérico | Keycloak; Cognito na AWS |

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

São números de uma máquina de desenvolvimento: comprovam o comportamento, não a capacidade em produção. Os 13 cenários de validação estão em [validacao-mvp.md](docs/validacao-mvp.md).

## Segurança

- **Autenticação:** as chamadas de negócio exigem token JWT assinado (somente RS256), com emissor, audiência e validade conferidos. O login usa Authorization Code com PKCE.
- **Isolamento:** a empresa vem sempre do token, nunca da requisição. O perfil é verificado no servidor.
- **TLS 1.2 ou superior** em todas as chamadas às APIs, também entre o balanceador e os serviços.
- **Dados financeiros:** valores e descrições não vão para os logs, e as respostas proíbem cache HTTP. O navegador mantém o token só na memória.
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
| Alertas para o Prometheus | [infra/observabilidade/alertas.yml](infra/observabilidade/alertas.yml) |

Os scripts valem para o ambiente local, no `kind` ou no Compose.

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

O desenho usa EKS para os serviços, RDS PostgreSQL Multi-AZ, DocumentDB ou MongoDB Atlas, Amazon MQ, ElastiCache, S3, Cognito e ALB com WAF. O modelo dos manifestos está em [infra/k8s/overlays/aws](infra/k8s/overlays/aws/kustomization.yaml).

A infraestrutura está configurada para Ohio (`us-east-2`). A estimativa mensal abaixo ainda é de São Paulo, com preços sob demanda e sem impostos:

| Combinação | Homologação | Produção inicial | Crescimento |
| :--- | ---: | ---: | ---: |
| **EKS + RDS + Redis (desenho atual)** | US$ 654 | **US$ 1.218** | US$ 3.026 |
| Fargate + RDS + Redis | US$ 506 | US$ 1.079 | US$ 3.000 |
| Fargate + Aurora, sem cache | US$ 497 | US$ 1.051 | US$ 3.236 |
| Fargate + RDS, sem cache | US$ 484 | US$ 1.035 | US$ 2.911 |

"Produção inicial" supõe 10 empresas com 1.000 lançamentos por dia cada; "Crescimento", 100 empresas. Tamanhos, hipóteses e comparação: [custos-aws.md](docs/decisoes/custos-aws.md).

## Transição a partir de um legado

Se já houver um sistema em uso, a troca é gradual (padrão *Strangler Fig*):

1. **Registrar no novo:** o Ingress direciona os novos lançamentos para a `core-api`; o legado fica só para consulta do histórico.
2. **Carregar o histórico:** uma carga inicial preenche os saldos do MongoDB; dali em diante, os eventos os mantêm.
3. **Conferir:** o saldo carregado é comparado ao do legado na data do corte, até a diferença ser zero.
4. **Migrar as consultas:** os usuários passam para a `reports-api` em grupos.
5. **Desligar o legado**, mantendo uma cópia para auditoria.

A migração das consultas pode ser desfeita redirecionando as rotas. Desfazer a do registro exige levar os lançamentos novos de volta ao legado, então ela deve começar com um grupo pequeno de empresas. A carga do histórico não faz parte deste MVP.

## Limites e evolução

- **Segundo MVP:** criptografia do corpo do lançamento (JWE), além do TLS.
- **Não testado:** o modelo da AWS em uma conta real e o DocumentDB com as transações do projeto.
- **Escala do relay:** hoje por CPU; o alvo é escalar pelos eventos pendentes, com KEDA.
- **Fora do escopo:** cadastro de comerciantes pela tela, contas bancárias, lançamentos previstos e histórico analítico.

## Estrutura do repositório

| Pasta | Conteúdo |
| :--- | :--- |
| `backend/` | Os quatro serviços Java |
| `frontend/` | Interface web |
| `infra/` | Compose, Kubernetes, testes de carga e scripts |
| `docs/` | Contratos, diagramas e decisões |
| `specs/` | Requisitos, plano e tarefas |

O que foi pedido está no [PRD.md](PRD.md); os requisitos detalhados, na [spec](specs/001-fluxo-caixa-diario/spec.md).
