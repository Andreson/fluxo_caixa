package br.com.fluxocaixa.relay.application.usecases;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import br.com.fluxocaixa.events.TransactionEvent;
import br.com.fluxocaixa.relay.infrastructure.Publicador;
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
import java.lang.reflect.Constructor;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;
import org.springframework.amqp.rabbit.connection.CorrelationData;
import org.springframework.jdbc.core.simple.JdbcClient;

class PublicarOutboxMetricasTest {

    @SuppressWarnings({"unchecked", "rawtypes"})
    @Test
    void registraPublicadosRetentativasEDuracaoDoLote() throws Exception {
        JdbcClient jdbc = mock();
        JdbcClient.StatementSpec stmt = mock();
        JdbcClient.MappedQuerySpec mapped = mock();
        Publicador publicador = mock();
        SimpleMeterRegistry metricas = new SimpleMeterRegistry();

        UUID idConfirmado = UUID.randomUUID();
        UUID idFalho = UUID.randomUUID();
        Object eventoOk = novoEvento(idConfirmado, TransactionEvent.RECORDED);
        Object eventoFalho = novoEvento(idFalho, TransactionEvent.RECORDED);

        when(jdbc.sql(anyString())).thenReturn(stmt);
        when(stmt.param(anyInt())).thenReturn(stmt);
        when(stmt.param(anyString(), any())).thenReturn(stmt);
        when(stmt.query(any(Class.class))).thenReturn(mapped);
        when(mapped.list()).thenReturn(List.of(eventoOk, eventoFalho));
        when(stmt.update()).thenReturn(1);

        CorrelationData confirmacaoOk = new CorrelationData(idConfirmado.toString());
        confirmacaoOk.getFuture().complete(new CorrelationData.Confirm(true, null));
        CorrelationData confirmacaoNack = new CorrelationData(idFalho.toString());
        confirmacaoNack.getFuture().complete(new CorrelationData.Confirm(false, "nack"));

        when(publicador.enviar(anyString(), any(UUID.class), anyString(), any()))
                .thenAnswer(inv -> idConfirmado.equals(inv.getArgument(1)) ? confirmacaoOk : confirmacaoNack);

        PublicarOutbox caso = new PublicarOutbox(jdbc, publicador, metricas);
        assertThat(caso.executar()).isFalse();

        assertThat(metricas.get("outbox.publicados").counter().count()).isEqualTo(1);
        assertThat(metricas.get("outbox.retentativas").counter().count()).isEqualTo(1);
        assertThat(metricas.get("outbox.lote.duracao").timer().count()).isEqualTo(1);
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    @Test
    void propagaTraceIdComNovoSpanIdAoPublicarNoRabbitmq() throws Exception {
        JdbcClient jdbc = mock();
        JdbcClient.StatementSpec stmt = mock();
        JdbcClient.MappedQuerySpec mapped = mock();
        Publicador publicador = mock();
        SimpleMeterRegistry metricas = new SimpleMeterRegistry();

        String traceId = "69553e501234567890abcdef12345678";
        String spanIdPai = "1111222233334444";
        String traceparentPai = "00-" + traceId + "-" + spanIdPai + "-01";
        UUID id = UUID.randomUUID();
        Object evento = novoEvento(id, TransactionEvent.RECORDED, traceparentPai);

        when(jdbc.sql(anyString())).thenReturn(stmt);
        when(stmt.param(anyInt())).thenReturn(stmt);
        when(stmt.param(anyString(), any())).thenReturn(stmt);
        when(stmt.query(any(Class.class))).thenReturn(mapped);
        when(mapped.list()).thenReturn(List.of(evento));
        when(stmt.update()).thenReturn(1);

        CorrelationData confirmacao = new CorrelationData(id.toString());
        confirmacao.getFuture().complete(new CorrelationData.Confirm(true, null));
        AtomicReference<String> traceparentEnviado = new AtomicReference<>();
        when(publicador.enviar(anyString(), any(UUID.class), anyString(), any())).thenAnswer(inv -> {
            Map<String, String> headers = inv.getArgument(3);
            traceparentEnviado.set(headers.get("traceparent"));
            return confirmacao;
        });

        try (SdkTracerProvider provider = SdkTracerProvider.builder()
                .addSpanProcessor(processadorDeTeste())
                .build()) {
            OpenTelemetrySdk sdk = OpenTelemetrySdk.builder()
                    .setTracerProvider(provider)
                    .setPropagators(ContextPropagators.create(W3CTraceContextPropagator.getInstance()))
                    .build();
            io.opentelemetry.api.trace.Tracer otel = sdk.getTracer("teste");
            PublicarOutbox caso = new PublicarOutbox(jdbc, publicador, metricas,
                    new OtelTracer(otel, new OtelCurrentTraceContext(), e -> {}),
                    new OtelPropagator(sdk.getPropagators(), otel));

            assertThat(caso.executar()).isFalse();
        }

        assertThat(metricas.get("outbox.publicados").counter().count()).isEqualTo(1);
        String[] partes = traceparentEnviado.get().split("-");
        assertThat(partes[1]).isEqualTo(traceId);
        assertThat(partes[2]).isNotEqualTo(spanIdPai);
    }

    private static Object novoEvento(UUID id, String tipo) throws Exception {
        return novoEvento(id, tipo, "00-69553e501234567890abcdef12345678-1111222233334444-01");
    }

    private static Object novoEvento(UUID id, String tipo, String traceparent) throws Exception {
        Class<?> classe = Class.forName(PublicarOutbox.class.getName() + "$Evento");
        Constructor<?> ctor = classe.getDeclaredConstructor(
                UUID.class, String.class, String.class, String.class, String.class);
        ctor.setAccessible(true);
        return ctor.newInstance(id, tipo, "{}", "corr-1", traceparent);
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
