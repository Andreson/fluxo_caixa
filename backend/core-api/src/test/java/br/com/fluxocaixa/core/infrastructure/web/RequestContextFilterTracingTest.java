package br.com.fluxocaixa.core.infrastructure.web;

import static org.assertj.core.api.Assertions.assertThat;

import br.com.fluxocaixa.core.infrastructure.web.model.Rastreamento;
import io.micrometer.tracing.Span;
import io.micrometer.tracing.Tracer;
import io.micrometer.tracing.otel.bridge.OtelCurrentTraceContext;
import io.micrometer.tracing.otel.bridge.OtelTracer;
import io.opentelemetry.context.Context;
import io.opentelemetry.sdk.OpenTelemetrySdk;
import io.opentelemetry.sdk.trace.ReadWriteSpan;
import io.opentelemetry.sdk.trace.ReadableSpan;
import io.opentelemetry.sdk.trace.SdkTracerProvider;
import io.opentelemetry.sdk.trace.SpanProcessor;
import io.opentelemetry.sdk.trace.samplers.Sampler;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;
import org.slf4j.MDC;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

class RequestContextFilterTracingTest {

    @Test
    void adotaSpanAtivoNoTraceparentENoMdcELimpaAoTerminar() throws Exception {
        try (SdkTracerProvider provider = SdkTracerProvider.builder()
                .addSpanProcessor(processadorDeTeste())
                .build()) {
            OpenTelemetrySdk sdk = OpenTelemetrySdk.builder().setTracerProvider(provider).build();
            OtelTracer tracer = new OtelTracer(
                    sdk.getTracer("teste"), new OtelCurrentTraceContext(), event -> {});
            RequestContextFilter filtro = new RequestContextFilter(tracer);

            AtomicReference<String> traceparentMdc = new AtomicReference<>();
            AtomicReference<String> traceIdMdc = new AtomicReference<>();
            AtomicReference<String> spanIdMdc = new AtomicReference<>();

            Span ativo = tracer.spanBuilder().name("http.test").start();
            try (Tracer.SpanInScope ignored = tracer.withSpan(ativo)) {
                filtro.doFilter(new MockHttpServletRequest("POST", "/v1/transactions"),
                        new MockHttpServletResponse(),
                        (req, res) -> {
                            traceparentMdc.set(MDC.get(Rastreamento.TRACEPARENT));
                            traceIdMdc.set(MDC.get("trace_id"));
                            spanIdMdc.set(MDC.get("span_id"));
                        });
            } finally {
                ativo.end();
            }

            assertThat(traceIdMdc.get()).isEqualTo(ativo.context().traceId());
            assertThat(spanIdMdc.get()).isEqualTo(ativo.context().spanId());
            assertThat(traceparentMdc.get())
                    .startsWith("00-" + ativo.context().traceId() + "-" + ativo.context().spanId() + "-");
            assertThat(MDC.get(Rastreamento.TRACEPARENT)).isNull();
            assertThat(MDC.get("trace_id")).isNull();
            assertThat(MDC.get("span_id")).isNull();
            assertThat(MDC.get(Rastreamento.CORRELATION_ID)).isNull();
        }
    }

    @Test
    void usaHeaderTraceparentQuandoTracingDesligado() throws Exception {
        RequestContextFilter filtro = new RequestContextFilter(Tracer.NOOP);
        String header = "00-69553e501234567890abcdef12345678-1111222233334444-01";
        MockHttpServletRequest req = new MockHttpServletRequest("GET", "/v1/categories");
        req.addHeader(Rastreamento.TRACEPARENT, header);

        AtomicReference<String> traceIdMdc = new AtomicReference<>();
        filtro.doFilter(req, new MockHttpServletResponse(), (r, s) -> traceIdMdc.set(MDC.get("trace_id")));

        assertThat(traceIdMdc.get()).isEqualTo("69553e501234567890abcdef12345678");
        assertThat(MDC.get("trace_id")).isNull();
    }

    @Test
    void preservaTraceIdRealQuandoSpanNaoAmostrado() throws Exception {
        try (SdkTracerProvider provider = SdkTracerProvider.builder()
                .addSpanProcessor(processadorDeTeste())
                .setSampler(Sampler.alwaysOff())
                .build()) {
            OpenTelemetrySdk sdk = OpenTelemetrySdk.builder().setTracerProvider(provider).build();
            OtelTracer tracer = new OtelTracer(
                    sdk.getTracer("teste"), new OtelCurrentTraceContext(), event -> {});
            RequestContextFilter filtro = new RequestContextFilter(tracer);

            AtomicReference<String> traceparentMdc = new AtomicReference<>();
            AtomicReference<String> traceIdMdc = new AtomicReference<>();
            AtomicReference<String> spanIdMdc = new AtomicReference<>();

            Span ativo = tracer.spanBuilder().name("http.test").start();
            assertThat(ativo.isNoop()).isTrue();
            try (Tracer.SpanInScope ignored = tracer.withSpan(ativo)) {
                filtro.doFilter(new MockHttpServletRequest("POST", "/v1/transactions"),
                        new MockHttpServletResponse(),
                        (req, res) -> {
                            traceparentMdc.set(MDC.get(Rastreamento.TRACEPARENT));
                            traceIdMdc.set(MDC.get("trace_id"));
                            spanIdMdc.set(MDC.get("span_id"));
                        });
            } finally {
                ativo.end();
            }

            assertThat(traceIdMdc.get())
                    .isEqualTo(ativo.context().traceId())
                    .isNotEqualTo("00000000000000000000000000000000");
            assertThat(spanIdMdc.get())
                    .isEqualTo(ativo.context().spanId())
                    .isNotEqualTo("0000000000000000");
            assertThat(traceparentMdc.get())
                    .isEqualTo("00-" + ativo.context().traceId() + "-" + ativo.context().spanId() + "-00");
            assertThat(MDC.get(Rastreamento.TRACEPARENT)).isNull();
            assertThat(MDC.get("trace_id")).isNull();
            assertThat(MDC.get("span_id")).isNull();
            assertThat(MDC.get(Rastreamento.CORRELATION_ID)).isNull();
        }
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
