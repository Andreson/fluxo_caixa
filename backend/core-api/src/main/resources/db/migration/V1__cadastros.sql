CREATE TABLE empresa (
    id            UUID PRIMARY KEY,
    razao_social  VARCHAR(200) NOT NULL,
    documento     VARCHAR(20)  NOT NULL UNIQUE,
    fuso_horario  VARCHAR(50)  NOT NULL DEFAULT 'America/Sao_Paulo',
    ativo         BOOLEAN      NOT NULL DEFAULT TRUE,
    criado_em     TIMESTAMPTZ  NOT NULL DEFAULT now()
);

CREATE TABLE empresa_sequencia (
    empresa_id        UUID PRIMARY KEY REFERENCES empresa (id),
    ultima_sequencia  BIGINT NOT NULL DEFAULT 0 CHECK (ultima_sequencia >= 0)
);

CREATE TABLE categoria (
    id          UUID PRIMARY KEY,
    empresa_id  UUID         NOT NULL REFERENCES empresa (id),
    nome        VARCHAR(120) NOT NULL CHECK (btrim(nome) <> ''),
    ativo       BOOLEAN      NOT NULL DEFAULT TRUE,
    UNIQUE (empresa_id, id)
);
CREATE UNIQUE INDEX uq_categoria_empresa_nome ON categoria (empresa_id, lower(nome));

CREATE TABLE meio_pagamento (
    id         UUID PRIMARY KEY,
    codigo     VARCHAR(30) NOT NULL UNIQUE,
    descricao  VARCHAR(80) NOT NULL
);
