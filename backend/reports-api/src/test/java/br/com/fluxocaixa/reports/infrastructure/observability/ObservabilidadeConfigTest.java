package br.com.fluxocaixa.reports.infrastructure.observability;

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
                .meterFilter(config.tagsComuns("reports-api"))
                .meterFilter(config.filtroMetricasEssenciais());
    }

    @Test
    void aceitaMetricasEssenciaisDeRelatoriosECache() {
        Gauge.builder("jvm.memory.used", () -> 1.0).register(metricas);
        Counter.builder("relatorio.cache").tag("resultado", "hit").register(metricas).increment();
        Counter.builder("exportacoes.solicitadas").register(metricas).increment();
        Counter.builder("exportacoes.processadas").tag("resultado", "concluida").register(metricas).increment();
        Timer http = Timer.builder("http.server.requests").tag("uri", "/v1/reports/daily-balance").register(metricas);
        Timer exp = Timer.builder("exportacoes.duracao").register(metricas);

        assertThat(metricas.find("relatorio.cache").tag("application", "reports-api").counter()).isNotNull();
        assertThat(metricas.find("exportacoes.solicitadas").tag("application", "reports-api").counter()).isNotNull();
        assertThat(metricas.find("exportacoes.processadas").tag("application", "reports-api").counter()).isNotNull();
        assertThat(http.takeSnapshot().histogramCounts()).hasSize(6);
        assertThat(exp.takeSnapshot().histogramCounts()).hasSize(5);
    }

    @Test
    void bloqueiaMetricasRuidosasEEndpointsInternos() {
        Counter.builder("logback.events").register(metricas).increment();
        Gauge.builder("jvm.classes.loaded", () -> 10.0).register(metricas);
        Timer.builder("http.server.requests").tag("uri", "/actuator/prometheus").register(metricas);
        Timer.builder("http.server.requests").tag("uri", "/swagger-ui/index.html").register(metricas);
        Timer.builder("http.server.requests").tag("uri", "/v3/api-docs/swagger-config").register(metricas);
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

        assertThat(predicado.test("http.server.requests", contexto("/actuator/prometheus"))).isFalse();
        assertThat(predicado.test("http.server.requests", contexto("/swagger-ui/index.html"))).isFalse();
        assertThat(predicado.test("http.server.requests", contexto("/v3/api-docs/swagger-config"))).isFalse();
        assertThat(predicado.test("http.server.requests", contexto("/v1/reports/daily-balance"))).isTrue();
    }

    private static ServerRequestObservationContext contexto(String servletPath) {
        MockHttpServletRequest req = new MockHttpServletRequest("GET", servletPath);
        req.setServletPath(servletPath);
        return new ServerRequestObservationContext(req, new MockHttpServletResponse());
    }
}
