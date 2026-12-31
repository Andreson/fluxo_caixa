package br.com.fluxocaixa.consolidation.infrastructure.observability;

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
                .meterFilter(config.tagsComuns("consumer-consolidation-data"))
                .meterFilter(config.filtroMetricasEssenciais());
    }

    @Test
    void aceitaMetricasDaConsolidacaoComBucketsDeSlo() {
        Timer atraso = Timer.builder("consolidacao.atraso").register(metricas);
        Timer duracao = Timer.builder("consolidacao.duracao").register(metricas);
        Counter.builder("consolidacao.dlq").register(metricas).increment();
        Counter.builder("consolidacao.processados").tag("resultado", "aplicado").register(metricas).increment();
        Counter.builder("consolidacao.retentativas").tag("motivo", "banco_indisponivel").register(metricas).increment();
        Gauge.builder("jvm.memory.used", () -> 10.0).register(metricas);

        assertThat(metricas.find("consolidacao.dlq").tag("application", "consumer-consolidation-data").counter())
                .isNotNull();
        assertThat(metricas.find("consolidacao.processados").tag("application", "consumer-consolidation-data").counter())
                .isNotNull();
        assertThat(metricas.find("consolidacao.retentativas").tag("application", "consumer-consolidation-data").counter())
                .isNotNull();
        assertThat(atraso.takeSnapshot().histogramCounts()).hasSize(5);
        assertThat(duracao.takeSnapshot().histogramCounts()).hasSize(5);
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
