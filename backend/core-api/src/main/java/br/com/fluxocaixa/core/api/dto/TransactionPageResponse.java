package br.com.fluxocaixa.core.api.dto;

import static io.swagger.v3.oas.annotations.media.Schema.RequiredMode.REQUIRED;

import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;
import java.util.List;

@Schema(name = "TransactionPage", description = "Página de lançamentos, do mais recente ao mais antigo")
public record TransactionPageResponse(
        @Schema(requiredMode = REQUIRED) List<TransactionResponse> items,
        @Schema(requiredMode = REQUIRED) @JsonProperty("has_next") boolean hasNext) {}
