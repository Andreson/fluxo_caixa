

Excelente estratégia para o desafio — o próprio enunciado cita a **Arquitetura de Transição (considerando uma migração de legado)** como um requisito diferencial. Apresentar um monólito simples e realista com seus débitos técnicos deixa muito clara a justificativa de negócio e técnica para a nova arquitetura em microsserviços/CQRS/RabbitMQ.

Abaixo está o desenho da **Arquitetura Legada (Monólito Simples)** pronta para você incluir na documentação do repositório (`docs/legacy-architecture.md` ou no `README.md`).

### **1\. Visão Geral da Arquitetura Legada (Monólito)**

O sistema legado é uma aplicação web monolítica tradicional (**Java/Spring Boot** ou **JEE/JSP** com Thymeleaf/Server-Side Rendering ou front-end acoplado), implantada em uma única instância (VM/EC2 ou servidor on-premise), conectada a um único banco relacional (PostgreSQL/MySQL) sem segregação de leitura/escrita, sem cache e sem mensageria assíncrona.

Todas as capacidades — cadastro de categorias, registro de lançamentos, estornos e cálculo do saldo diário consolidado — rodam no **mesmo processo JVM** e disputam **os mesmos recursos** (CPU, memória e pool de conexões do banco).

### **2\. Diagrama da Arquitetura Legada**

```
flowchart TB
    subgraph Users["Atores"]
        U["Comerciante / Operador de Caixa"]
    end

    subgraph LegacyHost["Servidor Único (VM / EC2)"]
        subgraph Monolith["Aplicação Monólito (fluxo-caixa-legado.jar)"]
            WEB["Camada Web / Controllers<br/>(Telas + API REST acopladas)"]
            TX_MOD["Módulo de Lançamentos<br/>(Débitos, Créditos, DELETE físico)"]
            REP_MOD["Módulo de Relatórios<br/>(SUM() e GROUP BY em tempo real)"]
            CAT_MOD["Módulo de Categorias &<br/>Comerciante"]
            POOL["Pool Único de Conexões<br/>(HikariCP compartilhado)"]

            WEB --> TX_MOD
            WEB --> REP_MOD
            WEB --> CAT_MOD
            TX_MOD --> POOL
            REP_MOD --> POOL
            CAT_MOD --> POOL
        end
    end

    DB[("Banco Único (PostgreSQL / MySQL)<br/>Schema único: public<br/>Sem réplicas / Sem cache")]
    FS[("Disco Local do Servidor<br/>(CSVs/PDFs gerados sincronamente)")]

    U -->|HTTPS direto / Sem Gateway| WEB
    POOL --> DB
    REP_MOD -->|Geração síncrona| FS
```

### **3\. Descrição dos Componentes**

| Componente | Responsabilidade no Legado | Problema / Débito Técnico Gerado |
| ----- | ----- | ----- |
| **Camada Web / Controllers** | Recebe requisições das telas do PDV e das consultas de relatório no mesmo servidor, sem API Gateway ou rate limiting. | Sem isolamento de tráfego; picos no relatório degradam o tempo de resposta do caixa. |
| **Módulo de Lançamentos** | Grava créditos e débitos diretamente na tabela `lancamentos`. Permite `UPDATE` de valores e `DELETE` físico em caso de erro. | **Perda de trilha de auditoria** e risco de duplicidade em retentativas de rede (sem `Idempotency-Key`). |
| **Módulo de Relatórios** | Calcula o saldo diário consolidado sob demanda executando `SUM()`, `GROUP BY` e `JOIN` direto na tabela transacional `lancamentos`. | **Gargalo crítico:** em dias de pico (50 req/s), as queries agregadas travam o banco e derrubam todo o sistema (inclusive os lançamentos). |
| **Módulo de Categorias & Comerciante** | CRUD básico acoplado às mesmas entidades JPA do lançamento. | Baixa coesão e dificuldade de evolução independente. |
| **Pool Único & Banco Único (`public`)** | Um único schema com `FOREIGN KEY` entre todas as tabelas e um único pool de conexões compartilhado por escrita e leitura. | **Ponto único de falha (SPOF)** e efeito *noisy neighbor*: leitura pesada esgota conexões e impede novas vendas. |
| **Disco Local (Exportações)** | Gera CSV/PDF na própria thread HTTP e salva no disco da VM. | Bloqueia threads da JVM, não escala horizontalmente (estado local) e causa timeout em períodos longos. |

### **4\. Como esse Legado Justifica a Nova Arquitetura (Para usar na entrevista)**

| Dor no Monólito Legado | Como a Arquitetura Alvo Resolve |
| ----- | ----- |
| Queda no relatório derruba o registro de lançamentos | Isolamento em 4 workloads independentes (`core-api`, `consumer-outbox-relay`, `consumer-consolidation-data`, `reports-api`) \+ comunicação assíncrona via **RabbitMQ**. |
| `SUM()` e `GROUP BY` em tempo real não suportam 50 req/s | **CQRS** com projeções pré-calculadas no `read_schema` \+ cache distribuído no **Redis** na `reports-api`. |
| `DELETE` físico e `UPDATE` de valores sem auditoria | Imutabilidade financeira com estorno (`reversal_of_id`) e registro histórico completo. |
| Lançamentos duplicados em queda/retry de rede | `Idempotency-Key` na `core-api` e tabela `processed_event` no `consumer-consolidation-data`. |
| Escala vertical limitada a 1 VM | Implantação em **Kubernetes (EKS)** com `HPA`, `Deployment`, `Service`, `Ingress` e pools de conexão (`HikariCP`) isolados. |
| Geração de relatórios trava a thread HTTP | Exportação assíncrona (`202 Accepted`) salvando no **AWS S3** com URL pré-assinada. |

### **5\. Dica de Transição (Strangler Fig Pattern)**

Na sua apresentação ou no `README.md`, você pode conectar os dois mundos em **3 fases rápidas**:

1. **Fase 1 (Coexistência):** Colocar um Ingress/API Gateway na frente do monólito e direcionar novos lançamentos para a `core-api`, mantendo leitura temporária via sincronização/CDC.  
2. **Fase 2 (Desafogamento da Leitura):** Ativar `consumer-consolidation-data` \+ `reports-api` com Redis e virar o tráfego de relatórios (50 req/s) para a nova arquitetura.  
3. **Fase 3 (Descomissionamento):** Migrar o histórico remanescente, validar conciliação de saldos e desligar o monólito legado.

Se quiser, posso adicionar essa seção de **Arquitetura Legada (As-Is)** diretamente no `docs/prd.md` ou gerar um arquivo separado `docs/legacy-architecture.md` pronto para o seu repositório.

