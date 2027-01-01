# CLAUDE.md

This file provides guidance to Claude Code (claude.ai/code) when working with code in this repository.

## Estado atual

Sistema de controle de fluxo de caixa diário. O andamento fica no `tasks.md` de cada pasta de `specs/`.

- **Pronto:** ambiente local (`infra/`) e os quatro serviços Java; imagens de todos no perfil `apps` do Compose e manifestos em `infra/k8s/`.
- **Pronto no `frontend/`:** todas as telas do MVP.
- **MVP concluído e validado:** specs 001, 002, 003, 005 e 006; resultados em `docs/validacao-*.md`. Aberto o JWE (T125 a T132 da spec 001), do segundo MVP. A spec 004 (perfil do usuário) só tem `spec.md`.
- **Homologação no ar** em ECS Fargate, com observabilidade (`docs/observabilidade.md`). Desenho em `docs/diagrams/data/implantacao-homologacao.puml`.
- **Só código, nunca aplicados na AWS:** `infra/ecs/dados`, `infra/ecs/api-gateway`, `infra/cognito` e `infra/s3`.

- `PRD.md`: **fonte da verdade técnica** (stack, dados, contratos). Leia a seção relevante antes de implementar; os IDs `RF-xxx`, `RNF-xxx` e `RN-xxx` servem para rastrear requisitos em specs e testes.
- `.specify/memory/constitution.md`: princípios do projeto; prevalece sobre os demais documentos.
- `specs/001-fluxo-caixa-diario/spec.md`: spec única do MVP (requisitos `FR-xxx`). Na mesma pasta: `plan.md`, `research.md` (decisões D1 a D12), `data-model.md`, `contracts/` e `quickstart.md`. Tarefas em `tasks.md`; continuar com `/speckit-implement`.
- `specs/002-outbox-cdc-schedule/`: modos de leitura do outbox (`OUTBOX_TYPE`), com decisões C1 a C11 em `research.md` e a troca de modo em `quickstart.md`. Resultados e recomendações de uso: `docs/decisoes/outbox-cdc.md`.
- `specs/003-subpacotes-por-papel/`: regra de subpacotes por papel da classe (tabela em Arquitetura).
- `specs/006-gestao-usuarios/`: cadastro, bloqueio e nova senha de usuários pelo Gerente (decisões U1 a U10 em `research.md`).
- `specs/005-exportacao-pdf/`: exportação em PDF com link temporário (decisões P1 a P7 em `research.md`).
- `.claude/hooks/guardas.py`: hooks que bloqueiam violações da constituição e classes no subpacote errado, e cobram testes e `swagger.yaml` ao encerrar. Se uma regra mudar, ajuste-o e rode `python3 .claude/hooks/test_guardas.py`; não contorne o bloqueio.
- `docs/diagrams/data/`: C1, C2, implantação da homologação e modelos de dados (`dados-*-mvp` e `dados-*-final`) em PlantUML. O `mvp` é o que está implementado e muda junto com o esquema; o `final` é evolução. Regenerar os SVG com `plantuml -tsvg docs/diagrams/data/*.puml`.
- Sistema legado (As Is) e transição por Strangler Fig: nas seções do `README.md`, com imagens em `assets/`. É proposta: não implementar sem pedido.
- `propmt_build_PRD.md` (só local, fora do Git): prompt que originou o PRD. **Está desatualizado e contradiz o PRD**: descreve CQRS em um único PostgreSQL (`read_schema`). Vale o PRD: MongoDB no read side.
- `harness_sdd_migra_o_cqrs_postgresql_mongodb.md` (só local, fora do Git): origem da separação PostgreSQL/MongoDB. O modelo de dados dele é maior que o MVP; vale o recorte do PRD §5.
- `schema.sql` (só local, fora do Git): **não usar como migration**. Traz o modelo completo e ainda mantém `saldo_diario_consolidado` no PostgreSQL.

## Estrutura do repositório

- `infra/`: `docker-compose.yml`, `k8s/` (Kustomize; ver `infra/k8s/README.md`), `ecs/` (homologação), demais módulos Terraform, `k6/`, configuração de mensageria
- Toda a infraestrutura AWS em `infra/` e `.github/` usa obrigatoriamente a região `us-east-2` (Ohio, PRD RNF-011), validada por `infra/scripts/test_ecs.py`.
- `backend/`: projeto Maven multi-módulo com os quatro workloads Java
- `frontend/`: interface web em React + TypeScript + Vite
- `docs/postman/`: coleção para testes manuais das duas APIs

## Comandos

```bash
infra/scripts/preparar-ambiente.sh                        # uma vez: senhas (infra/.env) e certificados
docker compose -f infra/docker-compose.yml up -d --wait
infra/scripts/run-backend.sh                              # os quatro serviços; run-core-api.sh sobe só a core-api
OUTBOX_TYPE=CDC infra/scripts/run-backend.sh              # outbox por CDC; o padrão é SCHEDULE

# Sistema inteiro em contêineres, no lugar de run-backend.sh e do Vite (usa as mesmas portas); abre em https://localhost:5173
docker compose -f infra/docker-compose.yml --profile apps up -d --build --wait
docker compose -f infra/docker-compose.yml --profile apps rm -sf core-api producer-outbox-relay consumer-consolidation-data reports-api frontend

# O mesmo em um cluster kind; também usa a porta 5173. "remover" apaga só o cluster
infra/scripts/k8s-local.sh
CLUSTER=minikube VERSAO=<commit> infra/scripts/k8s-local.sh   # imagens do GHCR, com volta automática; é o que o deploy executa
python3 infra/scripts/test_k8s.py          # ao mudar infra/k8s

mvn -f backend/pom.xml test                # unitários (*Test.java)
mvn -f backend/pom.xml verify              # inclui integração (*IT.java, Testcontainers) e cobertura
mvn -f backend/pom.xml verify -Popenapi    # regenera docs/openapi/{modulo}/swagger.yaml (feito pelo OpenApiIT)

# Um único teste
mvn -f backend/pom.xml test -pl core-api -am -Dtest='NomeDaClasseTest#metodo' -Dsurefire.failIfNoSpecifiedTests=false
mvn -f backend/pom.xml verify -pl core-api -am -Dit.test=NomeDaClasseIT -Dfailsafe.failIfNoSpecifiedTests=false

npm --prefix frontend test                 # também: run lint, run build
npm --prefix frontend run dev              # https://localhost:5173, com /api/* encaminhado às APIs locais
PW_CHANNEL=chrome npm --prefix frontend run e2e   # usa o Chrome instalado; exige o ambiente local no ar
```

- No frontend, os tokens ficam só na memória; ao recarregar, a sessão é retomada no provedor com `prompt=none` (research D16). Lançamento e estorno usam `httpClient.gravar` e, em `SituacaoNaoConfirmada`, reenvia com a mesma chave.
- Toda tela nova entra em `tests/e2e/acessibilidade.spec.ts` (WCAG 2.2 AA em 360 e 1280 px). O navegador só pode guardar indicadores, nunca dado financeiro (research D16 a D18).
- Usuários de desenvolvimento: `infra/keycloak/README.md`. Swagger UI: `https://localhost:8443/api/core/swagger-ui/index.html` e `https://localhost:8444/api/reports/swagger-ui/index.html`. Saúde e métricas: portas internas 9081 (core), 9082 (relay), 9083 (consolidação) e 9084 (reports).
- Identidade visual: `frontend/src/estilo.css` e o tema de login em `infra/keycloak/tema` usam as mesmas cores e fonte; mude os dois juntos.
- CI em `.github/workflows/ci.yml`: testa tudo e, na `main`, publica as imagens. O deploy fica em repositório privado (`infra/deploy/README.md`): nunca ligar um runner próprio a este repositório, que é público.
- Terraform pelo GitHub Actions: `docs/terraform-actions.md` (workflows `terraform-*.yml`, state no S3, trava em `conferir_plano.py`). Ao mudar variáveis de um módulo, ajuste o workflow dele e rode `test_terraform_actions.py`.
- ECS Fargate (`infra/ecs/README.md`): `infra/scripts/ecs.py` implanta as aplicações; em homologação, `ecs_conteineres.py` implanta PostgreSQL, MongoDB, RabbitMQ, Redis e Keycloak em contêineres; em produção, eles são serviços gerenciados (`infra/ecs/dados`). Ao mudar, rode `test_ecs.py` e `test_ecs_conteineres.py`. **Cada contêiner tem o próprio workflow (`deploy-ecs-<contêiner>.yml`), que implanta só ele:** nunca criar opção "todos", lista de escolha ou `matrix`; contêiner novo exige workflow novo. Única exceção: `UmbrellaApiDeploy` (`umbrella-api-deploy.yml`), só pelo botão, reimplanta os quatro serviços Java juntos (verificado por `test_workflows_ecs.py`). Todo deploy de contêiner no ECS é pelo GitHub Actions; cada push na `main` implanta as cinco aplicações na homologação depois do CI (o relay, depois da `core-api`), e bancos só pelo botão; o ambiente `aws` é a homologação e não pede aprovação, `producao` e `aws-infra` (Terraform) sempre pedem; o Terraform só cria infraestrutura e não pode definir tarefas nem serviços. A homologação está no ar em Ohio; a produção não foi criada.
- `infra/bastionhost/`: ponte privada para acessar os bancos da homologação pelo DataGrip, por túnel do Session Manager. State só na máquina do usuário; usar os bancos só para consulta.
- Operação: `infra/scripts/` tem `reprocessar-dlq.sh`, `reconstruir-projecoes.sh`, `verificar-logs.sh`, `conferir_saldos.py`, `teste_link_pdf.py` (vencimento do link do PDF em até 3 minutos; nunca esperar os 15) e `teste-isolamento.sh` (usam `ambiente.sh` ou o Compose). Alertas: `infra/observabilidade/`.
- Os testes de integração usam contêineres reais com os usuários e permissões de `infra/`; nas APIs, estendem `IntegracaoBase`.
- O Keycloak guarda tudo no volume `keycloak-dados`: mudar `realm-fluxo-caixa.json` não altera um volume existente; `infra/scripts/atualizar-realm.sh` leva as mudanças da gestão de usuários e mantém senhas. O token vale 4 minutos: testes longos precisam renová-lo.
- Os scripts `run-*.sh` executam os jars de `target/`: pare-os antes de rodar `verify`.
- No MongoDB, datas de negócio são texto ISO (`yyyy-MM-dd`) e ids são texto; instantes são `Date`.

## Arquitetura

Stack: Java 25, Spring Boot 4.2.1, Flyway, Springdoc OpenAPI 3.3.x (exemplos da linha 3.x do Boot podem não valer: starters renomeados e Jackson 3). São quatro workloads, com CQRS em bancos físicos distintos:

```
ESCRITA   core-api ──(mesma transação)──> PostgreSQL: lancamento_caixa + outbox_event
                                               │
          producer-outbox-relay <──────────────┘ (OUTBOX_TYPE: SCHEDULE ou CDC)
                    │
          RabbitMQ: exchange cashflow.events ──> consolidation.transactions.q (+ retry e DLQ)
                                               │
LEITURA   consumer-consolidation-data <────────┘
                    │ (uma transação)
          MongoDB: saldo_diario_consolidado, totais_diarios, extrato_lancamentos, controle
                    │
          reports-api <──> Redis
```

Há **um único caminho** do PostgreSQL ao MongoDB: outbox + RabbitMQ. Não há Kafka nem Debezium.

- **Leitura do outbox:** `EstrategiaOutbox` tem duas implementações, `OutboxSchedule` (padrão) e `OutboxCdc` (replicação lógica do PostgreSQL). Elas só descobrem eventos; publicar é sempre com `PublicarOutbox`. Garantia nova vai em `GarantiasOutbox`, que roda nos dois modos.
- **Várias instâncias do relay:** todas trabalham; o lote é reservado com `SKIP LOCKED`, e `controle_heartbeat` garante um heartbeat por ciclo. Não introduzir líder nem estado por réplica.
- **CDC:** o aviso só acorda a instância. O slot é um por conexão e temporário de propósito, para o PostgreSQL não acumular log com o serviço parado; a retomada usa os eventos `PENDING`. Não trocar por slot permanente.
- **Fronteira dos bancos:** `core-api` e `producer-outbox-relay` só acessam PostgreSQL; `consumer-consolidation-data` e `reports-api` só acessam MongoDB.
- **Evento desnormalizado:** o payload leva nomes de categoria e meio de pagamento, para o consumidor nunca consultar o lado de escrita.
- **Atualidade:** sequência contígua por empresa mais heartbeat do relay; é assim que a `reports-api` detecta eventos faltantes (research D1).
- **Ordem não garantida:** a consolidação precisa ser comutativa, inclusive quando o estorno chega antes do original.
- **Nomes:** tabelas, collections e valores em português (`ENTRADA`/`SAIDA`, `LIQUIDADO`/`ESTORNADO`); rotas REST e eventos em inglês. O "comerciante" da spec é a tabela `empresa`.

**Subpacotes por papel (obrigatório, verificado pelo hook):** nunca misturar classes de dados com classes de lógica no mesmo pacote.

| Pacote | Dados (DTO, VO, `record`, `enum`, entidade) | Lógica |
| :--- | :--- | :--- |
| `api` | `dto` | `controllers`; erros e utilitários em `support` |
| `application` | `dto` | `usecases` |
| `domain` | `model` (inclui `record` com regra própria) | `services` |
| `infrastructure/persistence` e `infrastructure/mongo` | `entities` | `repositories`; conexão, índices e transações em `config` |
| demais de `infrastructure` | `<pacote>/model` | o próprio pacote técnico |

- Exceções ficam em `exceptions`, dentro do pacote de origem.
- `record` ou `enum` dentro de classe de lógica só se for `private`.
- Deixar `public` apenas o que outro subpacote usa. A cobertura mínima do JaCoCo segue os pacotes `domain.*` e `application.*`.

Pontos que atravessam os módulos:

- **Isolamento de falhas:** a `core-api` precisa continuar disponível com `reports-api`, `consumer-consolidation-data` ou Redis fora do ar.
- **Idempotência nas duas pontas:** `Idempotency-Key` única por comerciante na `core-api`; `eventos_processados` no consumidor. As projeções e esse registro são gravados na mesma transação MongoDB, e o `ack` só sai após o commit. Por isso o MongoDB precisa ser replica set, inclusive localmente e nos testes.
- **Corte diário:** segue o timezone do comerciante (padrão `America/Sao_Paulo`), não o do servidor.
- **Exportação de relatórios:** assíncrona (`202` + polling do job), válida por 15 min. O CSV tem download autenticado; o PDF sai por URL pré-assinada, que não renova o prazo e nunca vai para log (spec 005).
- **Usuários:** existem só no provedor de identidade; o PostgreSQL guarda validade e aviso (`senha_provisoria`), nunca a senha. Só a `core-api` usa a API administrativa, e nunca dentro do registro de lançamentos.
- **Rastreamento:** `correlation_id`/`traceparent` é propagado de HTTP até o MongoDB e também nos headers AMQP. O envio ao coletor é ligado por `OTEL_TRACING_ENABLED` (desligado por padrão; no ECS, `RASTREAMENTO_HABILITADO` no `ambiente.env`, só com o coletor no ar; ligado na homologação). Métrica nova só aparece se entrar na lista de `ObservabilidadeConfig` do serviço.

## Regras de negócio decididas

- **Perfis:** o Operador cadastra categorias e faz lançamentos, sem acesso a saldo ou relatórios. O Gerente faz o mesmo e também estorna, acessa relatórios, exporta e gere os usuários da própria empresa. Validar sempre no servidor.
- **Estorno:** conta no dia em que é feito; o original continua somando no próprio dia. É sempre total e não pode ser estornado.
- **Retroativo:** até 7 dias corridos, recalculando os saldos seguintes; data futura é recusada.
- **Saldo:** começa em zero e pode ficar negativo. Com filtro por tipo, categoria ou meio de pagamento, mostrar só os totais do recorte.
- **Atraso:** 95% dos lançamentos visíveis em até 60 s, incluindo o tempo em cache; exibir "atualizado até HH:MM".
- **Usuários:** bloqueio com efeito em até 5 minutos; ninguém desabilita a si mesmo nem o último Gerente ativo; senha provisória exibida uma vez e válida por 72 horas. Nunca registrar em log senha, nome ou e-mail.
- **Exportação:** CSV (separador `;`, vírgula decimal, saídas negativas) ou PDF, com os mesmos lançamentos; no ambiente local, o arquivo vai para o MinIO (compatível com S3).

## Restrições obrigatórias (PRD §8)

- Toda chamada REST exige JWT assinado em JWS (somente RS256; `alg: none` recusado) e trafega por TLS 1.2+. JWS só assina; quem criptografa é o TLS.
- JWE ficou para o segundo MVP (T125 a T132): não implementar agora. Quando vier, só no corpo do `POST /v1/transactions` (research D14).
- Nunca registrar em log corpo de requisição, valores ou descrições; respostas financeiras levam `Cache-Control: no-store`.
- Nunca fazer `DELETE` nem alterar valor em `lancamento_caixa`; a única mudança permitida é `status` para `ESTORNADO`. O estorno cria um lançamento inverso com `estorno_de_id`.
- Dinheiro sempre em `BigDecimal` (`NUMERIC` no PostgreSQL, `Decimal128` no MongoDB); nunca `Double` ou `Float`.
- Sem dual-write da `core-api` para o MongoDB, sem leitura do PostgreSQL pela `reports-api` e sem referências entre os dois bancos.
- Sem chamadas HTTP síncronas da `core-api` para a `reports-api`.
- Toda a infraestrutura na AWS fica em `us-east-2` (PRD RNF-011); `test_ecs.py` recusa outra região em `infra/`.
- Apenas `core-api` (`/api/core`) e `reports-api` (`/api/reports`) são expostas no Ingress, além do frontend.
- Todo endpoint criado ou alterado exige anotações OpenAPI completas (`@Tag`, `@Operation`, `@ApiResponses`, `@Schema`) e o `swagger.yaml` regenerado. Erros seguem RFC 7807.
- Uma tarefa só está concluída com testes automatizados escritos e passando; bug corrigido exige teste de regressão. Cobertura mínima de 80% no domínio e casos de uso; a integração usa Testcontainers com os serviços reais.

## Ordem de implementação

1. Fundação (multi-módulo Maven, `docker-compose.yml`, Flyway, Springdoc)
2. `core-api`
3. `producer-outbox-relay` e topologia RabbitMQ
4. `consumer-consolidation-data` e `reports-api`
5. `frontend/`
6. Manifestos `infra/k8s/`, carga k6 e `README.md`

## Decisões em aberto

Nenhuma no momento. Custos na AWS: `docs/decisoes/custos-aws.md` (hipótese adotada: 10 empresas no início e 100 no crescimento).
