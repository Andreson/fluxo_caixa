-- O heartbeat leva o nome da empresa ao lado de leitura, que o mostra nos documentos exportados.
GRANT SELECT (razao_social) ON empresa TO outbox_relay;
