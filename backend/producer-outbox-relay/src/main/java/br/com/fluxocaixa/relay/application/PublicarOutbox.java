package br.com.fluxocaixa.relay.application;

import br.com.fluxocaixa.events.TransactionEvent;
import br.com.fluxocaixa.relay.infrastructure.Publicador;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.amqp.AmqpException;
import org.springframework.amqp.rabbit.connection.CorrelationData;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Publica eventos pendentes do outbox, buscados pelo próprio serviço ou indicados por id. As linhas ficam bloqueadas até o fim da transação, e outra instância as pula.
 * Se o processo cair após publicar, o lote é reenviado; o consumidor descarta as duplicatas.
 */
@Service
public class PublicarOutbox {

    public static final int LOTE = 100;
    private static final int ESPERA_MAXIMA_S = 30;
    private static final Duration ESPERA_CONFIRMACAO = Duration.ofSeconds(5);
    private static final Logger LOG = LoggerFactory.getLogger(PublicarOutbox.class);

    private record Evento(UUID id, String eventType, String payload, String correlationId, String traceparent) {}

    private final JdbcClient jdbc;
    private final Publicador publicador;

    public PublicarOutbox(JdbcClient jdbc, Publicador publicador) {
        this.jdbc = jdbc;
        this.publicador = publicador;
    }

    /** @return verdadeiro se o lote veio cheio e foi todo publicado, ou seja, pode haver mais */
    @Transactional
    public boolean executar() {
        List<Evento> eventos = jdbc.sql("""
                        SELECT id, event_type, payload::text AS payload, correlation_id, traceparent
                        FROM outbox_event WHERE status = 'PENDING' AND next_attempt_at <= now()
                        ORDER BY next_attempt_at, sequencia LIMIT ? FOR UPDATE SKIP LOCKED""")
                .param(LOTE).query(Evento.class).list();
        return publicar(eventos) && eventos.size() == LOTE;
    }

    /**
     * Publica os eventos indicados que ainda estejam pendentes e livres.
     *
     * @return os ids que ainda não aparecem no banco
     */
    @Transactional
    public Set<UUID> executar(Collection<UUID> ids) {
        // Antes da busca: quem se tornar visível no meio do caminho é informado como ausente e volta depois.
        Set<UUID> ausentes = new HashSet<>(ids);
        jdbc.sql("SELECT id FROM outbox_event WHERE id IN (:ids)").param("ids", ids)
                .query(UUID.class).list().forEach(ausentes::remove);
        publicar(jdbc.sql("""
                        SELECT id, event_type, payload::text AS payload, correlation_id, traceparent
                        FROM outbox_event WHERE id IN (:ids) AND status = 'PENDING' AND next_attempt_at <= now()
                        ORDER BY sequencia FOR UPDATE SKIP LOCKED""")
                .param("ids", ids).query(Evento.class).list());
        return ausentes;
    }

    /** @return verdadeiro se todos foram confirmados pelo RabbitMQ */
    private boolean publicar(List<Evento> eventos) {
        if (eventos.isEmpty()) {
            return true;
        }
        Map<UUID, CorrelationData> envios = new LinkedHashMap<>();
        try {
            for (Evento e : eventos) {
                envios.put(e.id(), publicador.enviar(routingKey(e.eventType()), e.id(), e.payload(),
                        Map.of("correlation_id", e.correlationId(), "traceparent", e.traceparent())));
            }
        } catch (AmqpException e) {
            LOG.warn("RabbitMQ indisponível: {}", e.getClass().getSimpleName());
        }

        // Um só limite para o lote: a transação não pode ficar aberta por 100 esperas.
        Instant limite = Instant.now().plus(ESPERA_CONFIRMACAO);
        List<UUID> publicados = new ArrayList<>();
        List<UUID> pendentes = new ArrayList<>();
        for (Evento e : eventos) {
            CorrelationData envio = envios.get(e.id());
            (envio != null && Publicador.confirmado(envio, limite) ? publicados : pendentes).add(e.id());
        }
        if (!publicados.isEmpty()) {
            jdbc.sql("UPDATE outbox_event SET status = 'PUBLISHED', published_at = now() WHERE id IN (:ids)")
                    .param("ids", publicados).update();
        }
        if (!pendentes.isEmpty()) {
            LOG.warn("{} eventos aguardam nova tentativa", pendentes.size());
            jdbc.sql("""
                            UPDATE outbox_event SET retry_count = retry_count + 1,
                                next_attempt_at = now() + make_interval(secs => least(:maximo, power(2, least(retry_count, 10))))
                            WHERE id IN (:ids)""")
                    .param("maximo", ESPERA_MAXIMA_S).param("ids", pendentes).update();
        }
        return pendentes.isEmpty();
    }

    private static String routingKey(String eventType) {
        return switch (eventType) {
            case TransactionEvent.RECORDED -> "transaction.recorded";
            case TransactionEvent.REVERSED -> "transaction.reversed";
            default -> throw new IllegalStateException("Tipo de evento desconhecido: " + eventType);
        };
    }
}
