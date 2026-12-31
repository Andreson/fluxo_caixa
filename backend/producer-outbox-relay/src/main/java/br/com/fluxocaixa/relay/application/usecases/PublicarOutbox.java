package br.com.fluxocaixa.relay.application.usecases;

import br.com.fluxocaixa.events.TransactionEvent;
import br.com.fluxocaixa.relay.infrastructure.Publicador;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import io.micrometer.tracing.Span;
import io.micrometer.tracing.TraceContext;
import io.micrometer.tracing.Tracer;
import io.micrometer.tracing.propagation.Propagator;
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
import java.util.regex.Pattern;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.amqp.AmqpException;
import org.springframework.amqp.rabbit.connection.CorrelationData;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Publica um lote de eventos pendentes do outbox. As linhas ficam bloqueadas até o fim da transação, e
 * outra instância as pula: é assim que várias instâncias dividem o trabalho.
 * Se o processo cair após publicar, o lote é reenviado; o consumidor descarta as duplicatas.
 */
@Service
public class PublicarOutbox {

    public static final int LOTE = 100;
    private static final int ESPERA_MAXIMA_S = 30;
    private static final Map<String, String> ROTAS = Map.of(
            TransactionEvent.RECORDED, "transaction.recorded",
            TransactionEvent.REVERSED, "transaction.reversed");
    private static final Duration ESPERA_CONFIRMACAO = Duration.ofSeconds(5);
    private static final Pattern TRACEPARENT_VALIDO =
            Pattern.compile("00-(?!0{32})[0-9a-f]{32}-(?!0{16})[0-9a-f]{16}-[0-9a-f]{2}");
    private static final String TRACE_ID_ZERADO = "00000000000000000000000000000000";
    private static final String SPAN_ID_ZERADO = "0000000000000000";
    private static final Logger LOG = LoggerFactory.getLogger(PublicarOutbox.class);

    private record Evento(UUID id, String eventType, String payload, String correlationId, String traceparent) {}

    private final JdbcClient jdbc;
    private final Publicador publicador;
    private final MeterRegistry metricas;
    private final Tracer tracer;
    private final Propagator propagator;
    private final Counter contador;
    private final Counter retentativas;
    private final Timer duracaoLote;

    @Autowired
    public PublicarOutbox(JdbcClient jdbc, Publicador publicador, MeterRegistry metricas,
            ObjectProvider<Tracer> tracer, ObjectProvider<Propagator> propagator) {
        this(jdbc, publicador, metricas,
                tracer.getIfAvailable(() -> Tracer.NOOP),
                propagator.getIfAvailable(() -> Propagator.NOOP));
    }

    public PublicarOutbox(JdbcClient jdbc, Publicador publicador, MeterRegistry metricas) {
        this(jdbc, publicador, metricas, Tracer.NOOP, Propagator.NOOP);
    }

    PublicarOutbox(JdbcClient jdbc, Publicador publicador, MeterRegistry metricas,
            Tracer tracer, Propagator propagator) {
        this.jdbc = jdbc;
        this.publicador = publicador;
        this.metricas = metricas;
        this.tracer = tracer;
        this.propagator = propagator;
        this.contador = Counter.builder("outbox.publicados")
                .description("Eventos publicados por esta instância").register(metricas);
        this.retentativas = Counter.builder("outbox.retentativas")
                .description("Eventos agendados para nova tentativa de publicação").register(metricas);
        this.duracaoLote = Timer.builder("outbox.lote.duracao")
                .description("Tempo para publicar e confirmar um lote do outbox").register(metricas);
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

    /** @return os ids indicados que ainda não aparecem no banco */
    public Set<UUID> aindaNaoVisiveis(Collection<UUID> ids) {
        Set<UUID> ausentes = new HashSet<>(ids);
        jdbc.sql("SELECT id FROM outbox_event WHERE id IN (:ids)").param("ids", ids)
                .query(UUID.class).list().forEach(ausentes::remove);
        return ausentes;
    }

    /** @return verdadeiro se todos foram confirmados pelo RabbitMQ */
    private boolean publicar(List<Evento> lote) {
        List<Evento> eventos = separarInvalidos(lote);
        if (eventos.isEmpty()) {
            return true;
        }
        Timer.Sample amostra = Timer.start(metricas);
        try {
            Map<UUID, CorrelationData> envios = new LinkedHashMap<>();
            try {
                for (Evento e : eventos) {
                    envios.put(e.id(), publicarEvento(e));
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
                contador.increment(publicados.size());
            }
            if (!pendentes.isEmpty()) {
                retentativas.increment(pendentes.size());
                LOG.warn("{} eventos aguardam nova tentativa", pendentes.size());
                jdbc.sql("""
                                UPDATE outbox_event SET retry_count = retry_count + 1,
                                    next_attempt_at = now() + make_interval(secs => least(:maximo, power(2, least(retry_count, 10))))
                                WHERE id IN (:ids)""")
                        .param("maximo", ESPERA_MAXIMA_S).param("ids", pendentes).update();
            }
            return pendentes.isEmpty();
        } finally {
            amostra.stop(duracaoLote);
        }
    }

    private CorrelationData publicarEvento(Evento e) {
        Map<String, String> origem = e.traceparent() != null ? Map.of("traceparent", e.traceparent()) : Map.of();
        Span span = propagator.extract(origem, Map::get)
                .name("outbox.publish")
                .kind(Span.Kind.PRODUCER)
                .tag("event.type", e.eventType())
                .start();
        try (Tracer.SpanInScope ignored = tracer.withSpan(span)) {
            Map<String, String> headers = new LinkedHashMap<>();
            headers.put("correlation_id", e.correlationId());
            if (e.traceparent() != null) {
                headers.put("traceparent", e.traceparent());
            }
            if (contextoValido(span.context())) {
                propagator.inject(span.context(), headers, Map::put);
            }
            colocarMdc(e.correlationId(), headers.get("traceparent"));
            try {
                return publicador.enviar(ROTAS.get(e.eventType()), e.id(), e.payload(), headers);
            } catch (AmqpException ex) {
                span.tag("error.type", ex.getClass().getSimpleName());
                throw ex;
            } finally {
                limparMdc();
            }
        } finally {
            span.end();
        }
    }

    private static boolean contextoValido(TraceContext ctx) {
        return ctx != null
                && ctx.traceId() != null && !ctx.traceId().isBlank() && !TRACE_ID_ZERADO.equals(ctx.traceId())
                && ctx.spanId() != null && !ctx.spanId().isBlank() && !SPAN_ID_ZERADO.equals(ctx.spanId());
    }

    private static void colocarMdc(String correlationId, String traceparent) {
        MDC.put("correlation_id", String.valueOf(correlationId));
        if (traceparent != null && TRACEPARENT_VALIDO.matcher(traceparent).matches()) {
            String[] partes = traceparent.split("-");
            MDC.put("trace_id", partes[1]);
            MDC.put("span_id", partes[2]);
        }
    }

    private static void limparMdc() {
        MDC.remove("correlation_id");
        MDC.remove("trace_id");
        MDC.remove("span_id");
    }

    /**
     * Um evento de tipo desconhecido nunca poderá ser publicado e travaria os demais. Fica como FAILED, e o
     * relatório da empresa continua INCOMPLETO até a correção.
     */
    private List<Evento> separarInvalidos(List<Evento> lote) {
        List<UUID> invalidos = lote.stream().filter(e -> !ROTAS.containsKey(e.eventType())).map(Evento::id).toList();
        if (invalidos.isEmpty()) {
            return lote;
        }
        LOG.error("Eventos de tipo desconhecido marcados como FAILED: {}", invalidos);
        jdbc.sql("UPDATE outbox_event SET status = 'FAILED' WHERE id IN (:ids)").param("ids", invalidos).update();
        return lote.stream().filter(e -> ROTAS.containsKey(e.eventType())).toList();
    }
}
