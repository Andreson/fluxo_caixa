package br.com.fluxocaixa.consolidation.infrastructure.messaging;

import br.com.fluxocaixa.consolidation.application.usecases.ConsolidarLancamento;
import br.com.fluxocaixa.consolidation.application.usecases.ProcessarHeartbeat;
import br.com.fluxocaixa.consolidation.infrastructure.messaging.exceptions.MensagemInvalidaException;
import br.com.fluxocaixa.events.ConsolidationHeartbeat;
import br.com.fluxocaixa.events.TransactionEvent;
import com.mongodb.MongoException;
import com.rabbitmq.client.Channel;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import io.micrometer.tracing.Span;
import io.micrometer.tracing.TraceContext;
import io.micrometer.tracing.Tracer;
import io.micrometer.tracing.propagation.Propagator;
import java.io.IOException;
import java.time.Clock;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.regex.Pattern;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.amqp.rabbit.connection.CorrelationData;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataAccessException;
import org.springframework.stereotype.Component;
import org.springframework.transaction.TransactionException;

/**
 * O ack só sai após o commit. Falha do MongoDB devolve a mensagem à fila, sem limite de tentativas;
 * qualquer outra falha é tentada 5 vezes e vai para a DLQ (D6).
 */
@Component
class ConsolidacaoListener {

    static final String TENTATIVAS = "x-tentativas";
    /** Filas de espera entre as 5 tentativas. */
    private static final List<String> ESPERAS = List.of("5s", "5s", "30s", "30s");
    private static final Duration ESPERA_MAXIMA = Duration.ofSeconds(30);
    private static final Pattern TRACEPARENT_VALIDO =
            Pattern.compile("00-(?!0{32})[0-9a-f]{32}-(?!0{16})[0-9a-f]{16}-[0-9a-f]{2}");
    private static final String TRACE_ID_ZERADO = "00000000000000000000000000000000";
    private static final String SPAN_ID_ZERADO = "0000000000000000";
    private static final Logger LOG = LoggerFactory.getLogger(ConsolidacaoListener.class);

    private final LeitorMensagens leitor;
    private final ConsolidarLancamento consolidar;
    private final ProcessarHeartbeat heartbeat;
    private final RabbitTemplate rabbit;
    private final Clock relogio;
    private final Tracer tracer;
    private final Propagator propagator;
    private final Timer atraso;
    private final Timer duracao;
    private final Counter descartadas;
    private final Counter retentativasBanco;
    private final Counter retentativasProcessamento;
    private final AtomicInteger falhasSeguidas = new AtomicInteger();

    @Autowired
    ConsolidacaoListener(
            LeitorMensagens leitor, ConsolidarLancamento consolidar, ProcessarHeartbeat heartbeat,
            RabbitTemplate rabbit, Clock relogio, MeterRegistry metricas,
            ObjectProvider<Tracer> tracer, ObjectProvider<Propagator> propagator) {
        this(leitor, consolidar, heartbeat, rabbit, relogio, metricas,
                tracer.getIfAvailable(() -> Tracer.NOOP),
                propagator.getIfAvailable(() -> Propagator.NOOP));
    }

    ConsolidacaoListener(
            LeitorMensagens leitor, ConsolidarLancamento consolidar, ProcessarHeartbeat heartbeat,
            RabbitTemplate rabbit, Clock relogio, MeterRegistry metricas,
            Tracer tracer, Propagator propagator) {
        this.leitor = leitor;
        this.consolidar = consolidar;
        this.heartbeat = heartbeat;
        this.rabbit = rabbit;
        this.relogio = relogio;
        this.tracer = tracer;
        this.propagator = propagator;
        this.atraso = Timer.builder("consolidacao.atraso")
                .description("Do registro do lançamento até a consolidação").register(metricas);
        this.duracao = Timer.builder("consolidacao.duracao")
                .description("Tempo de processamento do evento na consolidação").register(metricas);
        this.descartadas = Counter.builder("consolidacao.dlq")
                .description("Mensagens enviadas à DLQ").register(metricas);
        this.retentativasBanco = Counter.builder("consolidacao.retentativas")
                .description("Retentativas de consumo por motivo")
                .tag("motivo", "banco_indisponivel")
                .register(metricas);
        this.retentativasProcessamento = Counter.builder("consolidacao.retentativas")
                .description("Retentativas de consumo por motivo")
                .tag("motivo", "erro_processamento")
                .register(metricas);
    }

    @RabbitListener(queues = "consolidation.transactions.q", ackMode = "MANUAL")
    void receber(Message mensagem, Channel canal) throws IOException {
        long tag = mensagem.getMessageProperties().getDeliveryTag();
        Object correlacao = mensagem.getMessageProperties().getHeader("correlation_id");
        Object headerTrace = mensagem.getMessageProperties().getHeader("traceparent");
        String traceparent = headerTrace instanceof String texto && !texto.isBlank() ? texto : null;
        Map<String, String> origem = traceparent != null ? Map.of("traceparent", traceparent) : Map.of();
        Span span = propagator.extract(origem, Map::get)
                .name("consolidation.process")
                .kind(Span.Kind.CONSUMER)
                .start();
        try (Tracer.SpanInScope ignored = tracer.withSpan(span)) {
            colocarMdc(correlacao, span, traceparent);
            try {
                processar(mensagem);
                falhasSeguidas.set(0);
                canal.basicAck(tag, false);
            } catch (DataAccessException | MongoException | TransactionException e) {
                span.tag("error.type", e.getClass().getSimpleName());
                retentativasBanco.increment();
                LOG.warn("MongoDB indisponível, a mensagem volta à fila: {}", e.getClass().getSimpleName());
                devolver(canal, tag);
            } catch (RuntimeException e) {
                span.tag("error.type", e.getClass().getSimpleName());
                // A mensagem de MensagemInvalidaException é nossa; as demais podem conter dados financeiros.
                String motivo = e instanceof MensagemInvalidaException ? e.getMessage() : e.getClass().getName();
                if (encaminhar(mensagem, motivo)) {
                    canal.basicAck(tag, false);
                } else {
                    devolver(canal, tag);
                }
            } finally {
                limparMdc();
            }
        } finally {
            span.end();
        }
    }

    private static void colocarMdc(Object correlacao, Span span, String traceparent) {
        MDC.put("correlation_id", String.valueOf(correlacao));
        if (contextoValido(span.context())) {
            MDC.put("trace_id", span.context().traceId());
            MDC.put("span_id", span.context().spanId());
        } else if (traceparent != null && TRACEPARENT_VALIDO.matcher(traceparent).matches()) {
            String[] partes = traceparent.split("-");
            MDC.put("trace_id", partes[1]);
            MDC.put("span_id", partes[2]);
        }
    }

    private static boolean contextoValido(TraceContext ctx) {
        return ctx != null
                && ctx.traceId() != null && !ctx.traceId().isBlank() && !TRACE_ID_ZERADO.equals(ctx.traceId())
                && ctx.spanId() != null && !ctx.spanId().isBlank() && !SPAN_ID_ZERADO.equals(ctx.spanId());
    }

    private static void limparMdc() {
        MDC.remove("correlation_id");
        MDC.remove("trace_id");
        MDC.remove("span_id");
    }

    private void processar(Message mensagem) {
        switch (leitor.ler(mensagem.getBody())) {
            case TransactionEvent evento -> {
                duracao.record(() -> consolidar.executar(evento));
                atraso.record(Duration.between(evento.criadoEm(), relogio.instant()));
                LOG.info("Lançamento consolidado: {}", evento.lancamentoId());
            }
            case ConsolidationHeartbeat h -> heartbeat.executar(h);
            default -> throw new IllegalStateException("Mensagem sem tratamento");
        }
    }

    /** Espera antes de devolver: com o banco fora do ar, todas as mensagens falhariam em sequência. */
    private void devolver(Channel canal, long tag) throws IOException {
        long espera = Math.min(ESPERA_MAXIMA.toMillis(), 500L << Math.min(falhasSeguidas.getAndIncrement(), 10));
        try {
            Thread.sleep(espera);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        canal.basicNack(tag, false, true);
    }

    private boolean encaminhar(Message mensagem, String motivo) {
        Integer anteriores = mensagem.getMessageProperties().getHeader(TENTATIVAS);
        int tentativa = (anteriores == null ? 0 : anteriores) + 1;
        mensagem.getMessageProperties().setHeader(TENTATIVAS, tentativa);
        boolean esgotou = tentativa > ESPERAS.size();
        String exchange = esgotou ? "cashflow.dlx" : "cashflow.retry";
        String destino = esgotou ? "consolidation.transactions" : ESPERAS.get(tentativa - 1);
        try {
            CorrelationData envio = new CorrelationData();
            rabbit.send(exchange, destino, mensagem, envio);
            boolean aceito = envio.getFuture().get(5, TimeUnit.SECONDS).ack() && envio.getReturned() == null;
            if (aceito && esgotou) {
                descartadas.increment();
                LOG.error("Mensagem enviada à DLQ após {} tentativas: {}", tentativa, motivo);
            } else if (aceito) {
                retentativasProcessamento.increment();
                LOG.warn("Tentativa {} falhou: {}", tentativa, motivo);
            }
            return aceito;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return false;
        } catch (Exception e) {
            LOG.warn("Não foi possível encaminhar a mensagem: {}", e.getClass().getSimpleName());
            return false;
        }
    }
}
