package br.com.fluxocaixa.reports.infrastructure.observability;

import io.micrometer.core.instrument.Meter;
import io.micrometer.core.instrument.Tags;
import io.micrometer.core.instrument.config.MeterFilter;
import io.micrometer.core.instrument.config.MeterFilterReply;
import io.micrometer.core.instrument.distribution.DistributionStatisticConfig;
import io.micrometer.observation.ObservationPredicate;
import io.opentelemetry.sdk.trace.IdGenerator;
import jakarta.servlet.http.HttpServletRequest;
import java.time.Duration;
import java.time.Instant;
import java.util.Set;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.micrometer.tracing.opentelemetry.autoconfigure.SdkTracerProviderBuilderCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.server.observation.ServerRequestObservationContext;

/**
 * Restringe as métricas exportadas aos sinais RED, USE e indicadores de cache/exportação essenciais,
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
            "http.server.requests",
            "relatorio.cache",
            "exportacoes.solicitadas",
            "exportacoes.processadas",
            "exportacoes.duracao");

    private static final double[] BUCKETS_HTTP = {
            Duration.ofMillis(50).toNanos(),
            Duration.ofMillis(100).toNanos(),
            Duration.ofMillis(250).toNanos(),
            Duration.ofMillis(500).toNanos(),
            Duration.ofSeconds(1).toNanos(),
            Duration.ofSeconds(2).toNanos()
    };

    private static final double[] BUCKETS_EXPORTACAO = {
            Duration.ofMillis(200).toNanos(),
            Duration.ofSeconds(1).toNanos(),
            Duration.ofSeconds(5).toNanos(),
            Duration.ofSeconds(15).toNanos(),
            Duration.ofSeconds(60).toNanos()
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
                if (!PERMITIDAS.contains(id.getName())) {
                    return MeterFilterReply.DENY;
                }
                if ("http.server.requests".equals(id.getName()) && uriExcluida(id.getTag("uri"))) {
                    return MeterFilterReply.DENY;
                }
                return MeterFilterReply.NEUTRAL;
            }

            @Override
            public DistributionStatisticConfig configure(Meter.Id id, DistributionStatisticConfig config) {
                if ("http.server.requests".equals(id.getName())) {
                    return DistributionStatisticConfig.builder()
                            .serviceLevelObjectives(BUCKETS_HTTP)
                            .build()
                            .merge(config);
                }
                if ("exportacoes.duracao".equals(id.getName())) {
                    return DistributionStatisticConfig.builder()
                            .serviceLevelObjectives(BUCKETS_EXPORTACAO)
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

    @Bean
    ObservationPredicate ignorarRotasInternas() {
        return (nome, contexto) -> {
            if (contexto instanceof ServerRequestObservationContext servidor
                    && servidor.getCarrier() instanceof HttpServletRequest requisicao) {
                String caminho = requisicao.getServletPath();
                return !caminho.startsWith("/actuator")
                        && !caminho.startsWith("/swagger-ui")
                        && !caminho.startsWith("/v3/api-docs");
            }
            return true;
        };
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

    private static boolean uriExcluida(String uri) {
        return uri == null
                || "UNKNOWN".equals(uri)
                || "NOT_FOUND".equals(uri)
                || uri.startsWith("/actuator")
                || uri.startsWith("/swagger-ui")
                || uri.startsWith("/v3/api-docs");
    }
}
