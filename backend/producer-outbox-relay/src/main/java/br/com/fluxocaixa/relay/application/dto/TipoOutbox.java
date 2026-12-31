package br.com.fluxocaixa.relay.application.dto;

import java.util.Arrays;
import java.util.Locale;

/** Valores aceitos em OUTBOX_TYPE. */
public enum TipoOutbox {
    /** Busca periódica por eventos pendentes. */
    SCHEDULE,
    /** Aviso de cada evento confirmado, pela replicação lógica do PostgreSQL. */
    CDC;

    /** Sem valor, usa SCHEDULE. */
    public static TipoOutbox de(String valor) {
        if (valor == null || valor.isBlank()) {
            return SCHEDULE;
        }
        String nome = valor.strip().toUpperCase(Locale.ROOT);
        return Arrays.stream(values()).filter(t -> t.name().equals(nome)).findFirst()
                .orElseThrow(() -> new IllegalArgumentException(
                        "OUTBOX_TYPE inválido: '" + valor + "'. Valores aceitos: " + Arrays.toString(values())));
    }
}
