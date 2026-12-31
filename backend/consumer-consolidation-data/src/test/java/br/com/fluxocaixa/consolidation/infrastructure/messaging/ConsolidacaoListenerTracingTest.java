package br.com.fluxocaixa.consolidation.infrastructure.messaging;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import br.com.fluxocaixa.consolidation.application.usecases.ConsolidarLancamento;
import br.com.fluxocaixa.consolidation.application.usecases.ProcessarHeartbeat;
import br.com.fluxocaixa.events.TransactionEvent;
import com.rabbitmq.client.Channel;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import io.micrometer.tracing.otel.bridge.OtelCurrentTraceContext;
import io.micrometer.tracing.otel.bridge.OtelPropagator;
import io.micrometer.tracing.otel.bridge.OtelTracer;
import io.opentelemetry.api.trace.propagation.W3CTraceContextPropagator;
import io.opentelemetry.context.Context;
import io.opentelemetry.context.propagation.ContextPropagators;
import io.opentelemetry.sdk.OpenTelemetrySdk;
import io.opentelemetry.sdk.trace.ReadWriteSpan;
import io.opentelemetry.sdk.trace.ReadableSpan;
import io.opentelemetry.sdk.trace.SdkTracerProvider;
import io.opentelemetry.sdk.trace.SpanProcessor;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;
import org.slf4j.MDC;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.MessageProperties;
import org.springframework.amqp.rabbit.core.RabbitTemplate;

class ConsolidacaoListenerTracingTest {

    @Test
    void continuaTraceDoRabbitmqEPopulaMdcELimpaAoTerminar() throws Exception {
        LeitorMensagens leitor = mock();
        ConsolidarLancamento consolidar = mock();
        ProcessarHeartbeat heartbeat = mock();
        RabbitTemplate rabbit = mock();
        Channel canal = mock();
        SimpleMeterRegistry metricas = new SimpleMeterRegistry();

        Instant agora = Instant.parse("2026-12-31T12:00:00Z");
        TransactionEvent evento = new TransactionEvent(
                UUID.randomUUID(), TransactionEvent.RECORDED, TransactionEvent.SCHEMA_VERSION, "corr-123",
                UUID.randomUUID(), "America/Sao_Paulo", 1L, UUID.randomUUID(), null,
                new TransactionEvent.Categoria(UUID.randomUUID(), "Vendas"),
                new TransactionEvent.MeioPagamento("PIX", "PIX"),
                "ENTRADA", "LIQUIDADO", "Venda", "10.00", LocalDate.of(2026, 12, 31), agora.minusSeconds(2),
                "operador.a");
        when(leitor.ler(any())).thenReturn(evento);

        String traceId = "69553e501234567890abcdef12345678";
        String spanIdPai = "aaaabbbbccccdddd";
        MessageProperties props = new MessageProperties();
        props.setDeliveryTag(7L);
        props.setHeader("correlation_id", "corr-123");
        props.setHeader("traceparent", "00-" + traceId + "-" + spanIdPai + "-01");
        Message mensagem = new Message("{}".getBytes(StandardCharsets.UTF_8), props);

        AtomicReference<String> correlationMdc = new AtomicReference<>();
        AtomicReference<String> traceIdMdc = new AtomicReference<>();
        AtomicReference<String> spanIdMdc = new AtomicReference<>();
        doAnswer(inv -> {
            correlationMdc.set(MDC.get("correlation_id"));
            traceIdMdc.set(MDC.get("trace_id"));
            spanIdMdc.set(MDC.get("span_id"));
            return null;
        }).when(consolidar).executar(evento);

        try (SdkTracerProvider provider = SdkTracerProvider.builder()
                .addSpanProcessor(processadorDeTeste())
                .build()) {
            OpenTelemetrySdk sdk = OpenTelemetrySdk.builder()
                    .setTracerProvider(provider)
                    .setPropagators(ContextPropagators.create(W3CTraceContextPropagator.getInstance()))
                    .build();
            io.opentelemetry.api.trace.Tracer otel = sdk.getTracer("teste");
            ConsolidacaoListener listener = new ConsolidacaoListener(
                    leitor, consolidar, heartbeat, rabbit, Clock.fixed(agora, ZoneOffset.UTC), metricas,
                    new OtelTracer(otel, new OtelCurrentTraceContext(), e -> {}),
                    new OtelPropagator(sdk.getPropagators(), otel));

            listener.receber(mensagem, canal);
        }

        verify(canal).basicAck(7L, false);
        assertThat(correlationMdc.get()).isEqualTo("corr-123");
        assertThat(traceIdMdc.get()).isEqualTo(traceId);
        assertThat(spanIdMdc.get()).matches("[0-9a-f]{16}").isNotEqualTo(spanIdPai);
        assertThat(MDC.get("correlation_id")).isNull();
        assertThat(MDC.get("trace_id")).isNull();
        assertThat(MDC.get("span_id")).isNull();
    }

    private static SpanProcessor processadorDeTeste() {
        return new SpanProcessor() {
            @Override
            public void onStart(Context parentContext, ReadWriteSpan span) {}

            @Override
            public boolean isStartRequired() {
                return false;
            }

            @Override
            public void onEnd(ReadableSpan span) {}

            @Override
            public boolean isEndRequired() {
                return false;
            }
        };
    }
}
