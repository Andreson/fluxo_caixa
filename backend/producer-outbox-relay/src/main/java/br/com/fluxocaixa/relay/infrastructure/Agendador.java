package br.com.fluxocaixa.relay.infrastructure;

import br.com.fluxocaixa.relay.application.PublicarHeartbeat;
import br.com.fluxocaixa.relay.application.PublicarOutbox;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBooleanProperty;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;

@Configuration
@EnableScheduling
@ConditionalOnBooleanProperty(name = "app.relay.agendamento", matchIfMissing = true)
class Agendador {

    private final PublicarOutbox outbox;
    private final PublicarHeartbeat heartbeat;

    Agendador(PublicarOutbox outbox, PublicarHeartbeat heartbeat, JdbcClient jdbc, MeterRegistry metricas) {
        this.outbox = outbox;
        this.heartbeat = heartbeat;
        Gauge.builder("outbox.pendentes", jdbc, j -> j.sql(
                        "SELECT count(*) FROM outbox_event WHERE status = 'PENDING'").query(Long.class).single())
                .description("Eventos ainda não publicados").register(metricas);
    }

    @Scheduled(fixedDelay = 1_000)
    void publicarOutbox() {
        while (outbox.executar()) {
            // Esvazia o acúmulo sem esperar o próximo ciclo.
        }
    }

    @Scheduled(fixedDelay = 15_000)
    void publicarHeartbeat() {
        heartbeat.executar();
    }
}
