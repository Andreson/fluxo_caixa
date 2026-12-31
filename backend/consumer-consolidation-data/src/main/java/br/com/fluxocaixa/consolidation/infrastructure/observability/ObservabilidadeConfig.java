package br.com.fluxocaixa.consolidation.infrastructure.observability;

import io.micrometer.core.instrument.Meter;
import io.micrometer.core.instrument.Tags;
import io.micrometer.core.instrument.config.MeterFilter;
import io.micrometer.core.instrument.config.MeterFilterReply;
import io.micrometer.core.instrument.distribution.DistributionStatisticConfig;
import io.opentelemetry.sdk.trace.IdGenerator;
import java.time.Duration;
import java.time.Instant;
import java.util.Set;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.micrometer.tracing.opentelemetry.autoconfigure.SdkTracerProviderBuilderCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Restringe as métricas exportadas aos sinais USE e indicadores essenciais de consolidação (SLO NFR-004),
 * evitando ruído e alta cardinalidade (alinhado ao PRD §8 e à coleta via CloudWatch/EMF).
 */
@Configuration
class ObservabilidadeConfig {

    private static final Set<String> PERMITIDAS = Set.of(
            "jvm.memory.used",
            "jvm.memory.max",
            "jvm.gc.pause",
            "jvm.threads.live",
            "process.cpu.usage",
            "system.cpu.usage",
            "consolidacao.atraso",
            "consolidacao.dlq",
            "consolidacao.processados",
            "consolidacao.retentativas",
            "consolidacao.duracao");

    private static final double[] BUCKETS_ATRASO = {
            Duration.ofSeconds(1).toNanos(),
            Duration.ofSeconds(5).toNanos(),
            Duration.ofSeconds(15).toNanos(),
            Duration.ofSeconds(30).toNanos(),
            Duration.ofSeconds(60).toNanos()
    };

    private static final double[] BUCKETS_DURACAO = {
            Duration.ofMillis(50).toNanos(),
            Duration.ofMillis(200).toNanos(),
            Duration.ofSeconds(1).toNanos(),
            Duration.ofSeconds(5).toNanos(),
            Duration.ofSeconds(30).toNanos()
    };

    @Bean
    MeterFilter tagsComuns(@Value("${spring.application.name}") String aplicacao) {
        return MeterFilter.commonTags(Tags.of("application", aplicacao));
    }

    @Bean
    MeterFilter filtroMetricasEssenciais() {
        return new MeterFilter() {
            @Override
            public MeterFilterReply accept(Meter.Id id) {
                return PERMITIDAS.contains(id.getName()) ? MeterFilterReply.NEUTRAL : MeterFilterReply.DENY;
            }

            @Override
            public DistributionStatisticConfig configure(Meter.Id id, DistributionStatisticConfig config) {
                if ("consolidacao.atraso".equals(id.getName())) {
                    return DistributionStatisticConfig.builder()
                            .serviceLevelObjectives(BUCKETS_ATRASO)
                            .build()
                            .merge(config);
                }
                if ("consolidacao.duracao".equals(id.getName())) {
                    return DistributionStatisticConfig.builder()
                            .serviceLevelObjectives(BUCKETS_DURACAO)
                            .build()
                            .merge(config);
                }
                return config;
            }
        };
    }

    @Bean
    SdkTracerProviderBuilderCustomizer geradorIdXray() {
        return builder -> builder.setIdGenerator(xrayIdGenerator());
    }

    static IdGenerator xrayIdGenerator() {
        IdGenerator aleatorio = IdGenerator.random();
        return new IdGenerator() {
            @Override
            public String generateSpanId() {
                return aleatorio.generateSpanId();
            }

            @Override
            public String generateTraceId() {
                String timestamp = String.format("%08x", Instant.now().getEpochSecond() & 0xffffffffL);
                return timestamp + aleatorio.generateTraceId().substring(8);
            }
        };
    }
}
