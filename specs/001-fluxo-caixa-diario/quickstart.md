# Quickstart: validação de ponta a ponta

Guia para quando a implementação existir. Contratos em [contracts/](./contracts/); dados em [data-model.md](./data-model.md).

## Pré-requisitos

JDK 21 ou superior, Maven, Node.js, Docker em execução e k6.

## Subir e testar

```bash
docker compose -f infra/docker-compose.yml up -d --wait
mvn -f backend/pom.xml verify                 # unitários, integração e cobertura
mvn -f backend/pom.xml verify -Popenapi       # regenera docs/openapi/{modulo}/swagger.yaml
npm --prefix frontend ci && npm --prefix frontend test
npm --prefix frontend run e2e
```

O realm local traz duas empresas, cada uma com um operador e um gerente. As credenciais de desenvolvimento ficam documentadas em `infra/keycloak/`.

## Cenários

| # | Passos | Resultado esperado | Cobre |
| :-- | :--- | :--- | :--- |
| 1 | Registrar entrada de 100,00 e saída de 130,00 em empresa vazia | Fechamento de -30,00 e `ATUALIZADO` em até 60 s | US1, US2, SC-004 |
| 2 | Repetir a mesma chave; depois, a mesma chave com outro valor | `200` com o original; `409` | FR-004, SC-005 |
| 3 | Parar `consumer-consolidation-data` e `reports-api` por 30 min sob registro contínuo e religar (`teste-isolamento.sh 30`; sem o número, 10 min) | 100% confirmados; diferença de R$ 0,00 em até 15 min | SC-001, SC-002 |
| 4 | Parar só o relay por mais de 60 s | Relatório `INCOMPLETO`, horário congelado | FR-017 |
| 5 | Enviar um evento inválido à fila | Vai para a DLQ, gera alerta e não bloqueia os demais | FR-014 |
| 6 | Estornar hoje um lançamento de ontem | Ontem não muda; hoje recebe o inverso | US3 |
| 7 | Lançar com data de 3 dias atrás | Dia e seguintes recalculados, com aviso e causa | US4, FR-016 |
| 8 | Filtrar por categoria e PIX | Só totais; abertura e fechamento nulos | FR-019 |
| 9 | Exportar, baixar e tentar de novo após 15 min | CSV correto; depois, `410` | US6 |
| 10 | Operador acessar relatório; gerente da empresa B acessar recurso da empresa A | `403`; `404` | SC-006 |
| 11 | Chamar as APIs com token adulterado, expirado, de outra audiência ou com `alg: none` | `401` em todos os casos | NFR-006 |
| 12 | Chamar as APIs sem TLS | Requisição recusada, sem nenhum dado | NFR-006 |
| 13 | Registrar um lançamento e procurar valor e descrição nos logs dos quatro serviços | Nenhuma ocorrência; respostas com `Cache-Control: no-store` | NFR-009 |
| 14 | *(segundo MVP)* Com JWE exigido: enviar JWE válido, reenviar com a mesma chave, enviar JWE adulterado e enviar JSON | `201`; `200` com o original; `400`; `415` | NFR-010 |

Os cenários 1, 3 e 4 valem para os dois valores de `OUTBOX_TYPE`; a troca está no [quickstart da spec 002](../002-outbox-cdc-schedule/quickstart.md).

## Carga

```bash
k6 run infra/k6/load-test-reports.js
```

50 consultas por segundo por 10 min, misturando períodos e filtros. Critérios: falhas até 5%, p95 até 400 ms (500 ms com o cache desativado) e nenhum valor diferente do conjunto conhecido (NFR-002, NFR-003, SC-003).
