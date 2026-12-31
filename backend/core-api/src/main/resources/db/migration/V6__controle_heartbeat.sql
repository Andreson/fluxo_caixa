-- Uma linha só: permite que várias instâncias do producer-outbox-relay enviem um único heartbeat por ciclo.
CREATE TABLE controle_heartbeat (
    id         SMALLINT PRIMARY KEY DEFAULT 1 CHECK (id = 1),
    enviado_em TIMESTAMPTZ NOT NULL
);
INSERT INTO controle_heartbeat (enviado_em) VALUES ('-infinity');
GRANT SELECT, UPDATE ON controle_heartbeat TO outbox_relay;
