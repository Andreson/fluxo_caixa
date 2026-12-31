CREATE TABLE lancamento_caixa (
    id                  UUID PRIMARY KEY,
    empresa_id          UUID           NOT NULL REFERENCES empresa (id),
    categoria_id        UUID           NOT NULL,
    meio_pagamento_id   UUID           NOT NULL REFERENCES meio_pagamento (id),
    sequencia           BIGINT         NOT NULL CHECK (sequencia > 0),
    tipo                VARCHAR(10)    NOT NULL CHECK (tipo IN ('ENTRADA', 'SAIDA')),
    status              VARCHAR(10)    NOT NULL CHECK (status IN ('LIQUIDADO', 'ESTORNADO')),
    valor               NUMERIC(15, 2) NOT NULL CHECK (valor > 0),
    data_lancamento     DATE           NOT NULL,
    descricao           VARCHAR(200),
    estorno_de_id       UUID UNIQUE REFERENCES lancamento_caixa (id),
    motivo_estorno      VARCHAR(200),
    chave_idempotencia  VARCHAR(100)   NOT NULL,
    hash_requisicao     VARCHAR(64)    NOT NULL,
    criado_em           TIMESTAMPTZ    NOT NULL,
    criado_por          VARCHAR(255)   NOT NULL,
    -- A chave composta impede usar categoria de outra empresa.
    FOREIGN KEY (empresa_id, categoria_id) REFERENCES categoria (empresa_id, id),
    CONSTRAINT uq_lancamento_sequencia UNIQUE (empresa_id, sequencia),
    CONSTRAINT uq_lancamento_idempotencia UNIQUE (empresa_id, chave_idempotencia),
    CONSTRAINT ck_lancamento_motivo_estorno CHECK ((estorno_de_id IS NULL) = (motivo_estorno IS NULL))
);
CREATE INDEX ix_lancamento_recentes ON lancamento_caixa (empresa_id, criado_em DESC);

-- Princípio I: a única mudança aceita é LIQUIDADO -> ESTORNADO.
CREATE FUNCTION proteger_lancamento_caixa() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    IF TG_OP = 'UPDATE' THEN
        IF OLD.status = 'LIQUIDADO' AND NEW.status = 'ESTORNADO'
           AND to_jsonb(NEW) - 'status' = to_jsonb(OLD) - 'status' THEN
            RETURN NEW;
        END IF;
    END IF;
    RAISE EXCEPTION 'lancamento_caixa é imutável; corrija por estorno' USING ERRCODE = 'restrict_violation';
END;
$$;

CREATE TRIGGER tg_lancamento_imutavel BEFORE UPDATE OR DELETE ON lancamento_caixa
    FOR EACH ROW EXECUTE FUNCTION proteger_lancamento_caixa();
CREATE TRIGGER tg_lancamento_sem_truncate BEFORE TRUNCATE ON lancamento_caixa
    FOR EACH STATEMENT EXECUTE FUNCTION proteger_lancamento_caixa();
