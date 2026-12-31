# Data Model: Exportação do Extrato em PDF

## Exportação (`jobs_exportacao`, MongoDB)

| Campo | Tipo | Regra |
| :--- | :--- | :--- |
| `formato` | `CSV` ou `PDF` | Novo. Ausente significa `CSV` |
| `chaveArquivo` | texto | Termina em `.csv` ou `.pdf`, conforme o formato |

Os demais campos e as situações não mudam: `PENDENTE` → `PROCESSANDO` → `CONCLUIDA` → `EXPIRADA`, ou `FALHOU`.

## Link temporário (não é gravado)

| Campo | Regra |
| :--- | :--- |
| `url` | Um só objeto, só leitura |
| `expiraEm` | O mesmo `expiraEm` da exportação: conclusão + 15 minutos |

## Controle (`controle_consolidacao`, MongoDB)

| Campo | Tipo | Regra |
| :--- | :--- | :--- |
| `razaoSocial` | texto | Novo e opcional. Gravado pelo consumidor a cada heartbeat |

## Heartbeat (evento)

`razaoSocial`, texto opcional. `schemaVersion` continua 1, porque o campo novo é ignorado por quem não o conhece.

## PostgreSQL

Migration V8: `GRANT SELECT (razao_social) ON empresa TO outbox_relay`.

## Auditoria (`auditoria_leitura`)

| Ação | Quando |
| :--- | :--- |
| `EXPORTACAO_SOLICITADA` | Pedido, nos dois formatos |
| `EXPORTACAO_LINK_OBTIDO` | Nova. A cada link entregue |
| `EXPORTACAO_BAIXADA` | Download do CSV, como hoje |

## Conteúdo do PDF

- **Topo:** empresa, período, filtros, atualizado até, emissão no fuso da empresa e quem emitiu.
- **Totais:** entradas, saídas, resultado e quantidade. Nunca saldo.
- **Colunas:** data, tipo, categoria, meio de pagamento, descrição, valor e situação.
