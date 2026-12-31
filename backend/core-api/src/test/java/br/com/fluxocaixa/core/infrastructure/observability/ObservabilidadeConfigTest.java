package br.com.fluxocaixa.core.infrastructure.observability;

import static org.assertj.core.api.Assertions.assertThat;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.Timer;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import io.micrometer.observation.ObservationPredicate;
import io.opentelemetry.sdk.trace.IdGenerator;
import java.time.Instant;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.server.observation.ServerRequestObservationContext;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

class ObservabilidadeConfigTest {

    private SimpleMeterRegistry metricas;

    @BeforeEach
    void preparar() {
        ObservabilidadeConfig config = new ObservabilidadeConfig();
        metricas = new SimpleMeterRegistry();
        metricas.config()
                .meterFilter(config.tagsComuns("core-api"))
                .meterFilter(config.filtroMetricasEssenciais());
    }

    @Test
    void aceitaMetricasEssenciaisEAplicaTagDeAplicacao() {
        Gauge.builder("jvm.memory.used", () -> 1.0).register(metricas);
        Gauge.builder("hikaricp.connections.active", () -> 2.0).register(metricas);
        Counter.builder("lancamentos.registrados").tag("tipo", "ENTRADA").tag("idempotente", "false")
                .register(metricas).increment();
        Counter.builder("lancamentos.estornados").tag("idempotente", "false")
                .register(metricas).increment();
        Timer http = Timer.builder("http.server.requests").tag("uri", "/v1/transactions").register(metricas);

        assertThat(metricas.find("jvm.memory.used").tag("application", "core-api").gauge()).isNotNull();
        assertThat(metricas.find("hikaricp.connections.active").tag("application", "core-api").gauge()).isNotNull();
        assertThat(metricas.find("lancamentos.registrados").tag("application", "core-api").counter()).isNotNull();
        assertThat(metricas.find("lancamentos.estornados").tag("application", "core-api").counter()).isNotNull();
        assertThat(http.takeSnapshot().histogramCounts()).hasSize(6);
    }

    @Test
    void bloqueiaMetricasRuidosasEEndpointsInternos() {
        Counter.builder("logback.events").register(metricas).increment();
        Gauge.builder("jvm.classes.loaded", () -> 10.0).register(metricas);
        Gauge.builder("disk.free", () -> 100.0).register(metricas);
        Timer.builder("http.server.requests").tag("uri", "/actuator/health").register(metricas);
        Timer.builder("http.server.requests").tag("uri", "/swagger-ui/index.html").register(metricas);
        Timer.builder("http.server.requests").tag("uri", "/v3/api-docs").register(metricas);
        Timer.builder("http.server.requests").tag("uri", "UNKNOWN").register(metricas);
        Timer.builder("http.server.requests").tag("uri", "NOT_FOUND").register(metricas);

        assertThat(metricas.getMeters()).isEmpty();
    }

    @Test
    void geraTraceIdCompativelComAwsXray() {
        IdGenerator gerador = ObservabilidadeConfig.xrayIdGenerator();
        String traceId = gerador.generateTraceId();
        String spanId = gerador.generateSpanId();
        long agora = Instant.now().getEpochSecond();
        long timestampTrace = Long.parseUnsignedLong(traceId.substring(0, 8), 16);

        assertThat(traceId).matches("[0-9a-f]{32}");
        assertThat(spanId).matches("[0-9a-f]{16}");
        assertThat(Math.abs(timestampTrace - agora)).isLessThanOrEqualTo(5);
    }

    @Test
    void ignoraSpansDeActuatorESwagger() {
        ObservationPredicate predicado = new ObservabilidadeConfig().ignorarRotasInternas();

        assertThat(predicado.test("http.server.requests", contexto("/actuator/health"))).isFalse();
        assertThat(predicado.test("http.server.requests", contexto("/swagger-ui/index.html"))).isFalse();
        assertThat(predicado.test("http.server.requests", contexto("/v3/api-docs"))).isFalse();
        assertThat(predicado.test("http.server.requests", contexto("/v1/transactions"))).isTrue();
    }

    private static ServerRequestObservationContext contexto(String servletPath) {
        MockHttpServletRequest req = new MockHttpServletRequest("GET", servletPath);
        req.setServletPath(servletPath);
        return new ServerRequestObservationContext(req, new MockHttpServletResponse());
    }
}
