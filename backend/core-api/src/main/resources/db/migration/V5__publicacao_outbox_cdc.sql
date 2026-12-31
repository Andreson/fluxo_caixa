-- Usada pelo producer-outbox-relay quando OUTBOX_TYPE=CDC. Só o id e só inclusões:
-- o conteúdo do evento não sai pela replicação, e marcar como publicado não gera novo aviso.
CREATE PUBLICATION outbox_cdc FOR TABLE outbox_event (id) WITH (publish = 'insert');
