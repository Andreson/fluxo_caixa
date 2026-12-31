# Data Model: Gestão de Usuários pelo Gerente

## Usuário (provedor de identidade)

| Campo | Keycloak | Regra |
| :--- | :--- | :--- |
| Identificador | `id`, igual ao `sub` do token | UUID, gerado pelo provedor |
| Nome de usuário | `username` | `[a-z0-9._-]{3,50}`; único; não muda |
| Nome | `firstName` | 2 a 100 caracteres, sem caracteres de controle |
| E-mail | `email` | válido, até 254 caracteres; único |
| Empresa | atributo `empresa_id` | vem do token do autor; não muda |
| Perfil | grupo `OPERADOR` ou `GERENTE` | exatamente um |
| Situação | `enabled` | `true` = `ATIVO`, `false` = `DESABILITADO` |
| Troca pendente | ação `UPDATE_PASSWORD` | presente até o usuário criar a própria senha |

Ao alterar, ler a representação completa e devolvê-la com a mudança: um envio parcial pode apagar os atributos (**a confirmar**).

Usuários existentes têm nome e sobrenome separados; a lista mostra os dois juntos.

### Situações

```text
             cadastrar
                │
                ▼
   ┌───────── ATIVO ◄────────┐
   │ desabilitar             │ reabilitar
   └──────► DESABILITADO ────┘
```

- Repetir a operação na mesma situação não é erro e não muda nada.
- Reabilitar mantém o perfil e a senha.

## `senha_provisoria` (PostgreSQL, migration V7)

| Coluna | Tipo | Regra |
| :--- | :--- | :--- |
| `id` | `UUID` | chave primária |
| `usuario_id` | `UUID` | `sub` do usuário |
| `empresa_id` | `UUID` | referência a `empresa` |
| `motivo` | `VARCHAR(20)` | `CADASTRO` ou `REDEFINICAO` |
| `gerada_por` | `VARCHAR(255)` | nome de usuário do Gerente |
| `gerada_em` | `TIMESTAMPTZ` | |
| `expira_em` | `TIMESTAMPTZ` | `gerada_em` + 72 h |
| `situacao` | `VARCHAR(20)` | `PENDENTE`, `USADA`, `SUBSTITUIDA` ou `EXPIRADA` |
| `aviso_lido_em` | `TIMESTAMPTZ` | nulo até o usuário confirmar; só para `REDEFINICAO` |

- Nunca guarda a senha, nem cifrada, nem resumo dela.
- Índice único parcial em `usuario_id` onde `situacao = 'PENDENTE'`: há no máximo uma senha provisória em vigor.
- Índice parcial em `expira_em` onde `situacao = 'PENDENTE'`, para a rotina de vencimento.
- Permissões: `SELECT` e `INSERT` para `core_api`; `UPDATE` só em `situacao` e `aviso_lido_em`.

### Situações

| De | Para | Quando |
| :--- | :--- | :--- |
| `PENDENTE` | `USADA` | a rotina ou o aviso constata que o usuário trocou a senha |
| `PENDENTE` | `SUBSTITUIDA` | o Gerente gera outra |
| `PENDENTE` | `EXPIRADA` | passam 72 horas sem troca |

## Auditoria

Usa `log_auditoria`, sem mudança de estrutura, com `nome_entidade = 'usuario'` e `entidade_id` igual ao usuário afetado.

| Momento | Ações |
| :--- | :--- |
| Pedido, antes do provedor | `CADASTRO_PEDIDO`, `DESABILITACAO_PEDIDA`, `REABILITACAO_PEDIDA`, `SENHA_PEDIDA` |
| Resultado | `CADASTRO`, `DESABILITACAO`, `REABILITACAO`, `SENHA_GERADA`, `SENHA_EXPIRADA` |
| Recusa | `ACESSO_NEGADO`, já existente |

No `CADASTRO_PEDIDO` ainda não há identificador, então `entidade_id` fica nulo. Nome e e-mail nunca são gravados na auditoria.
