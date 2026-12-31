package br.com.fluxocaixa.core.api.dto;

import static io.swagger.v3.oas.annotations.media.Schema.RequiredMode.REQUIRED;

import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;
import java.util.List;

@Schema(name = "UserPage", description = "Até 20 usuários, em ordem de nome de usuário")
public record UserPageResponse(
        @Schema(requiredMode = REQUIRED) List<UserResponse> items,
        @Schema(requiredMode = REQUIRED) @JsonProperty("has_next") boolean hasNext) {}
