package br.com.fluxocaixa.relay.infrastructure;

import br.com.fluxocaixa.relay.application.dto.TipoOutbox;
import br.com.fluxocaixa.relay.application.usecases.EstrategiaOutbox;
import br.com.fluxocaixa.relay.application.usecases.PublicarOutbox;
import br.com.fluxocaixa.relay.infrastructure.cdc.OutboxCdc;
import br.com.fluxocaixa.relay.infrastructure.cdc.model.CdcProperties;
import br.com.fluxocaixa.relay.infrastructure.schedule.OutboxSchedule;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBooleanProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.scheduling.TaskScheduler;

/** Cria somente o modo indicado por OUTBOX_TYPE; o outro não abre conexão nem exige configuração. */
@Configuration
@ConditionalOnBooleanProperty(name = "app.relay.agendamento", matchIfMissing = true)
class ConfiguracaoOutbox {

    private static final Logger LOG = LoggerFactory.getLogger(ConfiguracaoOutbox.class);

    @Bean
    EstrategiaOutbox estrategiaOutbox(Environment env, PublicarOutbox publicar, TaskScheduler agendador,
            JdbcClient jdbc, MeterRegistry metricas) {
        TipoOutbox tipo = TipoOutbox.de(env.getProperty("app.outbox.tipo"));
        LOG.info("Modo de publicação do outbox: {}", tipo);
        Gauge.builder("outbox.modo", () -> 1).tag("tipo", tipo.name())
                .description("Modo de publicação ativo").register(metricas);
        return switch (tipo) {
            case SCHEDULE -> new OutboxSchedule(publicar, agendador);
            case CDC -> {
                OutboxCdc cdc = new OutboxCdc(publicar, agendador, new CdcProperties(
                        env.getRequiredProperty("app.outbox.cdc.url"),
                        env.getRequiredProperty("app.outbox.cdc.usuario"),
                        env.getProperty("app.outbox.cdc.senha")), jdbc);
                medirSlot(metricas, jdbc, cdc, "outbox.cdc.atraso", "confirmed_flush_lsn", "Log ainda não lido pelo CDC");
                medirSlot(metricas, jdbc, cdc, "outbox.cdc.retido", "restart_lsn", "Log retido no PostgreSQL para o CDC");
                yield cdc;
            }
        };
    }

    /** Sem slot ativo, a métrica fica sem valor (NaN). */
    private static void medirSlot(MeterRegistry metricas, JdbcClient jdbc, OutboxCdc cdc, String nome, String coluna,
            String descricao) {
        String sql = "SELECT pg_wal_lsn_diff(pg_current_wal_lsn(), " + coluna + ")::bigint "
                + "FROM pg_replication_slots WHERE slot_name = ?";
        Gauge.builder(nome, cdc, c -> jdbc.sql(sql).param(c.slot()).query(Long.class).optional()
                        .map(Long::doubleValue).orElse(Double.NaN))
                .baseUnit("bytes").description(descricao).register(metricas);
    }
}
