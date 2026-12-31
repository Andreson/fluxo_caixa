package br.com.fluxocaixa.relay;

import static org.assertj.core.api.Assertions.assertThat;

import br.com.fluxocaixa.relay.application.TipoOutbox;
import org.junit.jupiter.api.Test;
import org.springframework.test.context.TestPropertySource;

/** Sem OUTBOX_TYPE e sem senha do CDC: é a configuração dos ambientes atuais. */
@TestPropertySource(properties = {"OUTBOX_TYPE=", "OUTBOX_CDC_DB_PASSWORD="})
class OutboxScheduleIT extends GarantiasOutbox {

    @Override
    TipoOutbox tipoEsperado() {
        return TipoOutbox.SCHEDULE;
    }

    @Test
    void naoUsaRecursosDoCdc() {
        assertThat(banco.sql("SELECT count(*) FROM pg_replication_slots").query(Long.class).single()).isZero();
    }
}
