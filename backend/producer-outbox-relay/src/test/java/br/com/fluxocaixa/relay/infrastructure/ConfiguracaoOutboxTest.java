package br.com.fluxocaixa.relay.infrastructure;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

import br.com.fluxocaixa.relay.application.usecases.EstrategiaOutbox;
import br.com.fluxocaixa.relay.application.usecases.PublicarOutbox;
import br.com.fluxocaixa.relay.infrastructure.schedule.OutboxSchedule;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.scheduling.TaskScheduler;

class ConfiguracaoOutboxTest {

    private final ApplicationContextRunner contexto = new ApplicationContextRunner()
            .withUserConfiguration(ConfiguracaoOutbox.class)
            .withBean(PublicarOutbox.class, () -> mock(PublicarOutbox.class))
            .withBean(TaskScheduler.class, () -> mock(TaskScheduler.class))
            .withBean(JdbcClient.class, () -> mock(JdbcClient.class))
            .withBean(MeterRegistry.class, SimpleMeterRegistry::new);

    @Test
    void scheduleNaoExigeConfiguracaoDoCdc() {
        contexto.withPropertyValues("app.outbox.tipo=SCHEDULE").run(c -> {
            assertThat(c).getBean(EstrategiaOutbox.class).isInstanceOf(OutboxSchedule.class);
            MeterRegistry metricas = c.getBean(MeterRegistry.class);
            assertThat(metricas.get("outbox.modo").tag("tipo", "SCHEDULE").gauge().value()).isEqualTo(1);
            assertThat(metricas.find("outbox.cdc.retido").gauge()).isNull();
        });
    }

    @Test
    void valorInvalidoImpedeAInicializacao() {
        contexto.withPropertyValues("app.outbox.tipo=KAFKA").run(c ->
                assertThat(c).hasFailed().getFailure().rootCause().hasMessageContaining("OUTBOX_TYPE inválido"));
    }

    @Test
    void cdcSemSenhaImpedeAInicializacao() {
        contexto.withPropertyValues("app.outbox.tipo=CDC", "app.outbox.cdc.url=jdbc:postgresql://localhost/x",
                "app.outbox.cdc.usuario=outbox_cdc", "app.outbox.cdc.senha=").run(c ->
                assertThat(c).hasFailed().getFailure().rootCause().hasMessageContaining("OUTBOX_CDC_DB_PASSWORD"));
    }
}
