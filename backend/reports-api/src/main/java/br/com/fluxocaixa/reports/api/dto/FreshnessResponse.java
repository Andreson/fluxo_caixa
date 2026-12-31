package br.com.fluxocaixa.reports.api.dto;

import static io.swagger.v3.oas.annotations.media.Schema.RequiredMode.REQUIRED;

import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Duration;
import java.time.Instant;

@Schema(name = "Freshness", description = "Até quando os lançamentos estão totalmente consolidados")
record FreshnessResponse(
        @Schema(requiredMode = REQUIRED, description = "INCOMPLETO se houver pendência há mais de 60 s") Status status,
        @Schema(requiredMode = REQUIRED, nullable = true) @JsonProperty("updated_until") Instant updatedUntil,
        @Schema(requiredMode = REQUIRED, example = "America/Sao_Paulo") String timezone) {

    private static final Duration ATRASO_MAXIMO = Duration.ofSeconds(60);

    enum Status {
        ATUALIZADO,
        INCOMPLETO
    }

    static FreshnessResponse de(Instant atualizadoAte, String fuso, Instant agora) {
        boolean emDia = atualizadoAte != null && !atualizadoAte.isBefore(agora.minus(ATRASO_MAXIMO));
        return new FreshnessResponse(emDia ? Status.ATUALIZADO : Status.INCOMPLETO, atualizadoAte, fuso);
    }
}
