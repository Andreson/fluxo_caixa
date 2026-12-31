CREATE TABLE outbox_event (
    id               UUID PRIMARY KEY,
    empresa_id       UUID         NOT NULL REFERENCES empresa (id),
    sequencia        BIGINT       NOT NULL,
    aggregate_type   VARCHAR(50)  NOT NULL,
    aggregate_id     UUID         NOT NULL,
    event_type       VARCHAR(50)  NOT NULL,
    payload          JSONB        NOT NULL,
    correlation_id   VARCHAR(64)  NOT NULL,
    traceparent      VARCHAR(55)  NOT NULL,
    status           VARCHAR(10)  NOT NULL DEFAULT 'PENDING' CHECK (status IN ('PENDING', 'PUBLISHED', 'FAILED')),
    retry_count      INTEGER      NOT NULL DEFAULT 0,
    next_attempt_at  TIMESTAMPTZ  NOT NULL DEFAULT now(),
    created_at       TIMESTAMPTZ  NOT NULL DEFAULT now(),
    published_at     TIMESTAMPTZ,
    CONSTRAINT uq_outbox_sequencia UNIQUE (empresa_id, sequencia)
);
-- A restrição acima também atende à busca da última sequência por empresa.
CREATE INDEX ix_outbox_pendentes ON outbox_event (status, next_attempt_at);

CREATE TABLE log_auditoria (
    id             UUID PRIMARY KEY,
    empresa_id     UUID         NOT NULL,
    nome_entidade  VARCHAR(50)  NOT NULL,
    entidade_id    UUID,
    acao           VARCHAR(30)  NOT NULL,
    executado_por  VARCHAR(255) NOT NULL,
    executado_em   TIMESTAMPTZ  NOT NULL DEFAULT now()
);
CREATE INDEX ix_auditoria_empresa ON log_auditoria (empresa_id, executado_em);

-- Menor privilégio por serviço. Os usuários são criados por infra/postgres/init-usuarios.sh.
GRANT SELECT ON empresa, meio_pagamento TO core_api;
GRANT SELECT, INSERT ON categoria, lancamento_caixa, outbox_event TO core_api;
GRANT SELECT ON empresa_sequencia TO core_api;
GRANT UPDATE (ultima_sequencia) ON empresa_sequencia TO core_api;
GRANT UPDATE (status) ON lancamento_caixa TO core_api;
GRANT UPDATE (ativo) ON categoria TO core_api;
GRANT INSERT ON log_auditoria TO core_api;

GRANT SELECT ON outbox_event TO outbox_relay;
GRANT UPDATE (status, retry_count, next_attempt_at, published_at) ON outbox_event TO outbox_relay;
GRANT SELECT (id, ativo) ON empresa TO outbox_relay;
