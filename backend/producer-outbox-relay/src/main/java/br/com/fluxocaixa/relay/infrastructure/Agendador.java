package br.com.fluxocaixa.relay.infrastructure;

import br.com.fluxocaixa.relay.application.usecases.PublicarHeartbeat;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBooleanProperty;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;

/** O que não depende do modo de publicação: heartbeat e total de pendentes. */
@Configuration
@EnableScheduling
@ConditionalOnBooleanProperty(name = "app.relay.agendamento", matchIfMissing = true)
class Agendador {

    private final PublicarHeartbeat heartbeat;

    Agendador(PublicarHeartbeat heartbeat, JdbcClient jdbc, MeterRegistry metricas) {
        this.heartbeat = heartbeat;
        Gauge.builder("outbox.pendentes", jdbc, j -> j.sql(
                        "SELECT count(*) FROM outbox_event WHERE status = 'PENDING'").query(Long.class).single())
                .description("Eventos ainda não publicados").register(metricas);
        Gauge.builder("outbox.espera", jdbc, j -> j.sql("""
                        SELECT coalesce(extract(epoch FROM now() - min(created_at)), 0)
                        FROM outbox_event WHERE status = 'PENDING'""").query(Double.class).single())
                .baseUnit("seconds").description("Tempo de espera do evento pendente mais antigo").register(metricas);
        Gauge.builder("outbox.falhos", jdbc, j -> j.sql(
                        "SELECT count(*) FROM outbox_event WHERE status = 'FAILED'").query(Long.class).single())
                .description("Eventos que exigem correção manual").register(metricas);
    }

    /** Verifica a cada 5 s; o envio acontece a cada 15 s, por uma única instância. */
    @Scheduled(fixedDelay = 5_000)
    void publicarHeartbeat() {
        heartbeat.executar();
    }
}
