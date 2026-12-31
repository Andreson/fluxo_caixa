# Validação do MVP

Resultados dos 13 cenários do [quickstart](../specs/001-fluxo-caixa-diario/quickstart.md), executados em 2026-12-31 no cluster `kind` local, com o outbox em modo CDC e dados da empresa B. O cenário 14 (JWE) é do segundo MVP.

| # | Cenário | Resultado |
| :--- | :--- | :--- |
| 1 | Entrada de 100,00 e saída de 130,00 | Saldo variou -30,00 e ficou `ATUALIZADO` em 10 s. A empresa já tinha movimento; o caso com a empresa vazia está nos testes de integração |
| 2 | Repetir a chave; repetir com outro valor | `201`, `200` com o mesmo id e `409` |
| 3 | 30 min sem consolidação e relatórios | 3.601 de 3.601 confirmados; diferença de R$ 0,00 em 55 s |
| 4 | Relay parado por mais de 60 s | Registro continuou; relatório `INCOMPLETO` em 55 s, com horário congelado. Voltou a `ATUALIZADO` em 6 s |
| 5 | Evento inválido na fila | Os demais entraram em 8 s; o inválido chegou à DLQ em 63 s. A regra de alerta foi testada com `promtool`, sem um Prometheus em execução |
| 6 | Estornar hoje um lançamento de ontem | Ontem não mudou; hoje recebeu a saída de 50,00. Estornar o estorno: `409` |
| 7 | Lançamento com data de 3 dias atrás | Dia e seguintes subiram 7,00, com aviso e causa. 8 dias atrás e data futura: `422` |
| 8 | Filtro por categoria e Pix | Só totais; abertura e fechamento nulos |
| 9 | Exportar e baixar | CSV com os 5.650 lançamentos e a mesma soma do PostgreSQL. Após 15 min: `410` |
| 10 | Operador no relatório; gerente em recurso de outra empresa | `403`; `404` |
| 11 | Token adulterado, expirado, de outro emissor, com `alg: none` ou ausente | `401` nas duas APIs. Outra audiência: coberto pelos testes de integração |
| 12 | Chamar sem TLS | Nenhum dado entregue: `404` na borda local e `400` direto nas APIs. A conexão é aceita e a requisição, recusada |
| 13 | Procurar valor, descrição, motivo e token nos logs | Nenhuma ocorrência nos serviços, na borda, nos bancos e no Keycloak; respostas com `Cache-Control: no-store` |

## Carga

| Teste | Meta | Resultado |
| :--- | :--- | :--- |
| 50 consultas/s por 10 min, com cache | 95% em até 400 ms | 30.000 corretas; 95% em até 10 ms |
| O mesmo, sem cache e com o Redis parado | 95% em até 500 ms | 30.000 corretas; 95% em até 9 ms |
| 20 registros simultâneos na mesma empresa | 100% confirmados | 100%; 95% em até 243 ms |

Com esse volume, o cache não trouxe ganho mensurável. Os números são de uma máquina de desenvolvimento e não medem a capacidade em produção.

## Operação

| Script | Teste | Resultado |
| :--- | :--- | :--- |
| `reprocessar-dlq.sh` | Lançamento real desviado para a DLQ, junto com uma mensagem inválida | Relatório ficou `INCOMPLETO`; após o reprocessamento, saldo certo em até 10 s. A mensagem inválida continuou na DLQ |
| `reconstruir-projecoes.sh` | Apagar e refazer 6.445 lançamentos | 42 s; saldos, totais e extrato idênticos aos anteriores |
| `verificar-logs.sh` | Cenário 13 | Sem ocorrências |

## Homologação na AWS

Teste em 2026-12-31, em ECS Fargate (Ohio), com os bancos em contêineres e a versão `b145a7e`.

| Teste | Resultado |
| :--- | :--- |
| Login dos quatro usuários de teste | Aceito, com perfil e empresa corretos |
| Lançamento de R$ 1,00 até aparecer no saldo | 8 s, com situação `ATUALIZADO` |
| Reenvio com a mesma chave | `200`, sem duplicar |
| Estorno | Saldo voltou a R$ 0,00 em 8 s |
| Exportação em CSV e PDF | Os dois arquivos baixados; o PDF, por link temporário do S3 |
| Operador no relatório; chamada sem login | `403`; `401` |

Houve uma falha isolada de conexão com o Redis logo após a implantação; a consulta foi respondida sem o cache.

## Não medido

- **SC-007** (registrar em até 30 s): depende de um teste com usuários.
- Carga, falhas e capacidade na AWS.
- EKS e serviços gerenciados da AWS: os manifestos foram validados, mas não implantados.
