package br.com.fluxocaixa.relay.application.usecases;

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
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.interceptor.TransactionAspectSupport;
import tools.jackson.databind.json.JsonMapper;

/**
 * Informa, por empresa ativa, a última sequência confirmada no PostgreSQL (D1). Com várias instâncias, só a
 * primeira de cada ciclo envia.
 */
@Service
public class PublicarHeartbeat {

    private static final Logger LOG = LoggerFactory.getLogger(PublicarHeartbeat.class);

    /** Pouco menos que os 15 s do ciclo, para a mesma instância não perder a vez por milissegundos. */
    private static final int INTERVALO_MINIMO_S = 14;

    private final JdbcClient jdbc;
    private final Publicador publicador;
    private final JsonMapper json;

    public PublicarHeartbeat(JdbcClient jdbc, Publicador publicador, JsonMapper json) {
        this.jdbc = jdbc;
        this.publicador = publicador;
        this.json = json;
    }

    /** @return falso se outra instância já enviou neste ciclo */
    @Transactional
    public boolean executar() {
        // A linha fica bloqueada até o fim: quem esperou relê a condição e desiste.
        if (jdbc.sql("UPDATE controle_heartbeat SET enviado_em = now() WHERE enviado_em <= now() - make_interval(secs => ?)")
                .param(INTERVALO_MINIMO_S).update() == 0) {
            return false;
        }
        // now() é anterior à leitura: tudo o que foi confirmado até esse instante está na sequência.
        List<ConsolidationHeartbeat> heartbeats = jdbc.sql("""
                        SELECT e.id, e.razao_social, now() AS capturado_em,
                               COALESCE((SELECT max(o.sequencia) FROM outbox_event o WHERE o.empresa_id = e.id), 0) AS ultima
                        FROM empresa e WHERE e.ativo""")
                .query((rs, i) -> ConsolidationHeartbeat.de(rs.getObject("id", UUID.class), rs.getLong("ultima"),
                        rs.getTimestamp("capturado_em").toInstant(), rs.getString("razao_social")))
                .list();
        try {
            for (ConsolidationHeartbeat h : heartbeats) {
                UUID id = UUID.randomUUID();
                publicador.enviar("consolidation.heartbeat", id, json.writeValueAsString(h),
                        Map.of("correlation_id", id.toString()));
            }
        } catch (AmqpException e) {
            LOG.warn("Heartbeat não enviado: {}", e.getClass().getSimpleName());
            // Libera o ciclo para outra instância, que pode ter conexão.
            TransactionAspectSupport.currentTransactionStatus().setRollbackOnly();
        }
        return true;
    }
}
