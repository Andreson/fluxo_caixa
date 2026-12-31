package br.com.fluxocaixa.events;

import java.time.Instant;
import java.util.UUID;

/** Metadado de controle: última sequência confirmada da empresa. Nunca altera saldo. */
public record ConsolidationHeartbeat(
        String eventType, int schemaVersion, UUID empresaId, long ultimaSequencia, Instant capturadoEm) {

    public static final String TYPE = "ConsolidationHeartbeat";
    public static final int SCHEMA_VERSION = 1;

    public static ConsolidationHeartbeat de(UUID empresaId, long ultimaSequencia, Instant capturadoEm) {
        return new ConsolidationHeartbeat(TYPE, SCHEMA_VERSION, empresaId, ultimaSequencia, capturadoEm);
    }
}
