package br.com.fluxocaixa.core.api;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

@Schema(description = "Dados de uma nova categoria")
record CategoryRequest(
        @Schema(description = "Único por empresa, sem diferenciar maiúsculas", example = "Marketing")
        @NotBlank @Size(max = 120) @Pattern(regexp = TextoLivre.PADRAO, message = TextoLivre.MENSAGEM)
        String name) {}
