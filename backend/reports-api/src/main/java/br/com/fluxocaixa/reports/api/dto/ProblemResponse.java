package br.com.fluxocaixa.reports.api.dto;

import static io.swagger.v3.oas.annotations.media.Schema.RequiredMode.REQUIRED;

import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;
import java.net.URI;

/** Somente documentação: as respostas usam {@link org.springframework.http.ProblemDetail}. */
@Schema(name = "Problem", description = "Erro no formato RFC 7807")
public record ProblemResponse(
        @Schema(requiredMode = REQUIRED, example = "urn:fluxo-caixa:problema:periodo-invalido") URI type,
        @Schema(requiredMode = REQUIRED) String title,
        @Schema(requiredMode = REQUIRED) int status,
        String detail,
        @JsonProperty("correlation_id") String correlationId) {}
