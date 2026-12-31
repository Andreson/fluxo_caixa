package br.com.fluxocaixa.relay.application;

import br.com.fluxocaixa.events.ConsolidationHeartbeat;
import br.com.fluxocaixa.relay.infrastructure.Publicador;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.amqp.AmqpException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import tools.jackson.databind.json.JsonMapper;

/** Informa, por empresa ativa, a última sequência confirmada no PostgreSQL (D1). */
@Service
public class PublicarHeartbeat {

    private static final Logger LOG = LoggerFactory.getLogger(PublicarHeartbeat.class);

    private final JdbcClient jdbc;
    private final Publicador publicador;
    private final JsonMapper json;

    public PublicarHeartbeat(JdbcClient jdbc, Publicador publicador, JsonMapper json) {
        this.jdbc = jdbc;
        this.publicador = publicador;
        this.json = json;
    }

    public void executar() {
        // now() é anterior à leitura: tudo o que foi confirmado até esse instante está na sequência.
        List<ConsolidationHeartbeat> heartbeats = jdbc.sql("""
                        SELECT e.id, now() AS capturado_em,
                               COALESCE((SELECT max(o.sequencia) FROM outbox_event o WHERE o.empresa_id = e.id), 0) AS ultima
                        FROM empresa e WHERE e.ativo""")
                .query((rs, i) -> ConsolidationHeartbeat.de(rs.getObject("id", UUID.class), rs.getLong("ultima"),
                        rs.getTimestamp("capturado_em").toInstant()))
                .list();
        try {
            for (ConsolidationHeartbeat h : heartbeats) {
                UUID id = UUID.randomUUID();
                publicador.enviar("consolidation.heartbeat", id, json.writeValueAsString(h),
                        Map.of("correlation_id", id.toString()));
            }
        } catch (AmqpException e) {
            // Sem nova tentativa: o próximo heartbeat substitui este.
            LOG.warn("Heartbeat não enviado: {}", e.getClass().getSimpleName());
        }
    }
}
