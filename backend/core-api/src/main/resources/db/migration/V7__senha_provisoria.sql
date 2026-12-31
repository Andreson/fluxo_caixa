-- Validade das senhas provisórias e aviso ao usuário. Nunca guarda a senha, nem cifrada, nem resumo dela.
CREATE TABLE senha_provisoria (
    id            UUID PRIMARY KEY,
    usuario_id    UUID         NOT NULL, -- "sub" do provedor de identidade
    empresa_id    UUID         NOT NULL REFERENCES empresa (id),
    motivo        VARCHAR(20)  NOT NULL CHECK (motivo IN ('CADASTRO', 'REDEFINICAO')),
    gerada_por    VARCHAR(255) NOT NULL,
    gerada_em     TIMESTAMPTZ  NOT NULL,
    expira_em     TIMESTAMPTZ  NOT NULL,
    situacao      VARCHAR(20)  NOT NULL DEFAULT 'PENDENTE'
        CHECK (situacao IN ('PENDENTE', 'USADA', 'SUBSTITUIDA', 'EXPIRADA')),
    aviso_lido_em TIMESTAMPTZ,
    CONSTRAINT ck_senha_provisoria_validade CHECK (expira_em > gerada_em),
    CONSTRAINT ck_senha_provisoria_aviso CHECK (aviso_lido_em IS NULL OR motivo = 'REDEFINICAO')
);
-- No máximo uma senha provisória em vigor por usuário.
CREATE UNIQUE INDEX uq_senha_provisoria_pendente ON senha_provisoria (usuario_id) WHERE situacao = 'PENDENTE';
CREATE INDEX ix_senha_provisoria_vencimento ON senha_provisoria (expira_em) WHERE situacao = 'PENDENTE';
CREATE INDEX ix_senha_provisoria_aviso ON senha_provisoria (usuario_id)
    WHERE motivo = 'REDEFINICAO' AND aviso_lido_em IS NULL;

GRANT SELECT, INSERT ON senha_provisoria TO core_api;
GRANT UPDATE (situacao, aviso_lido_em) ON senha_provisoria TO core_api;
