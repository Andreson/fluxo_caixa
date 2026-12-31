package br.com.fluxocaixa.core.infrastructure.outbox;

import br.com.fluxocaixa.core.infrastructure.persistence.entities.LancamentoEntity;
import br.com.fluxocaixa.core.infrastructure.web.model.Rastreamento;
import br.com.fluxocaixa.events.TransactionEvent;
import java.time.ZoneId;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

/** Grava o evento desnormalizado na mesma transação do lançamento. */
@Component
@Transactional(propagation = Propagation.MANDATORY)
public class OutboxWriter {

    private final JdbcClient jdbc;
    private final JsonMapper json;

    public OutboxWriter(JdbcClient jdbc, JsonMapper json) {
        this.jdbc = jdbc;
        this.json = json;
    }

    public void gravar(LancamentoEntity l, ZoneId fuso) {
        Rastreamento rastreamento = Rastreamento.atual();
        UUID eventoId = UUID.randomUUID();
        String tipoEvento = l.getEstornoDeId() == null ? TransactionEvent.RECORDED : TransactionEvent.REVERSED;
        TransactionEvent evento = new TransactionEvent(
                eventoId, tipoEvento, TransactionEvent.SCHEMA_VERSION, rastreamento.correlationId(),
                l.getEmpresaId(), fuso.getId(), l.getSequencia(), l.getId(), l.getEstornoDeId(),
                new TransactionEvent.Categoria(l.getCategoria().getId(), l.getCategoria().getNome()),
                new TransactionEvent.MeioPagamento(
                        l.getMeioPagamento().getCodigo(), l.getMeioPagamento().getDescricao()),
                l.getTipo().name(), l.getStatus().name(), l.getDescricao(), l.getValor().toPlainString(),
                l.getDataLancamento(), l.getCriadoEm(), l.getCriadoPor());
        jdbc.sql("""
                        INSERT INTO outbox_event (id, empresa_id, sequencia, aggregate_type, aggregate_id,
                                                  event_type, payload, correlation_id, traceparent)
                        VALUES (?, ?, ?, 'lancamento_caixa', ?, ?, ?::jsonb, ?, ?)""")
                .params(eventoId, l.getEmpresaId(), l.getSequencia(), l.getId(), tipoEvento,
                        json.writeValueAsString(evento), rastreamento.correlationId(), rastreamento.traceparent())
                .update();
    }
}
