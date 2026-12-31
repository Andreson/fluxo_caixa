package br.com.fluxocaixa.relay.infrastructure.observability;

import static org.assertj.core.api.Assertions.assertThat;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.Timer;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import io.opentelemetry.sdk.trace.IdGenerator;
import java.time.Instant;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class ObservabilidadeConfigTest {

    private SimpleMeterRegistry metricas;

    @BeforeEach
    void preparar() {
        ObservabilidadeConfig config = new ObservabilidadeConfig();
        metricas = new SimpleMeterRegistry();
        metricas.config()
                .meterFilter(config.tagsComuns("producer-outbox-relay"))
                .meterFilter(config.filtroMetricasEssenciais());
    }

    @Test
    void aceitaMetricasDoOutboxEHikariComBucketsDeLote() {
        Gauge.builder("outbox.pendentes", () -> 1.0).register(metricas);
        Gauge.builder("outbox.espera", () -> 2.0).register(metricas);
        Gauge.builder("outbox.falhos", () -> 0.0).register(metricas);
        Counter.builder("outbox.publicados").register(metricas).increment();
        Counter.builder("outbox.retentativas").register(metricas).increment();
        Gauge.builder("outbox.modo", () -> 1.0).tag("tipo", "SCHEDULE").register(metricas);
        Gauge.builder("outbox.cdc.atraso", () -> 0.0).register(metricas);
        Gauge.builder("outbox.cdc.retido", () -> 0.0).register(metricas);
        Gauge.builder("hikaricp.connections.active", () -> 1.0).register(metricas);
        Gauge.builder("jvm.memory.used", () -> 10.0).register(metricas);
        Timer lote = Timer.builder("outbox.lote.duracao").register(metricas);

        assertThat(metricas.find("outbox.pendentes").tag("application", "producer-outbox-relay").gauge()).isNotNull();
        assertThat(metricas.find("outbox.espera").tag("application", "producer-outbox-relay").gauge()).isNotNull();
        assertThat(metricas.find("outbox.falhos").tag("application", "producer-outbox-relay").gauge()).isNotNull();
        assertThat(metricas.find("outbox.retentativas").tag("application", "producer-outbox-relay").counter()).isNotNull();
        assertThat(lote.takeSnapshot().histogramCounts()).hasSize(5);
    }

    @Test
    void bloqueiaMetricasRuidosas() {
        Timer.builder("http.server.requests").tag("uri", "/actuator/health").register(metricas);
        Counter.builder("logback.events").register(metricas).increment();
        Gauge.builder("jvm.classes.loaded", () -> 10.0).register(metricas);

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
}
