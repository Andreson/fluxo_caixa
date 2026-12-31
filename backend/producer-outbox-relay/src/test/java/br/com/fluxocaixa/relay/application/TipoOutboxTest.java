package br.com.fluxocaixa.relay.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import br.com.fluxocaixa.relay.application.dto.TipoOutbox;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;

class TipoOutboxTest {

    @ParameterizedTest
    @CsvSource({"SCHEDULE, SCHEDULE", "schedule, SCHEDULE", "CDC, CDC", "Cdc, CDC", "' cdc ', CDC"})
    void aceitaOsDoisModosSemDiferenciarMaiusculas(String valor, TipoOutbox esperado) {
        assertThat(TipoOutbox.de(valor)).isEqualTo(esperado);
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = {"", "  "})
    void semValorUsaSchedule(String valor) {
        assertThat(TipoOutbox.de(valor)).isEqualTo(TipoOutbox.SCHEDULE);
    }

    @Test
    void valorInvalidoInformaOsAceitos() {
        assertThatThrownBy(() -> TipoOutbox.de("KAFKA")).isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("OUTBOX_TYPE").hasMessageContaining("KAFKA")
                .hasMessageContaining("SCHEDULE").hasMessageContaining("CDC");
    }
}
