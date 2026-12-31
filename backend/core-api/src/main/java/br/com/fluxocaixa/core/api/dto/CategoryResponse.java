package br.com.fluxocaixa.core.api.dto;

import static io.swagger.v3.oas.annotations.media.Schema.RequiredMode.REQUIRED;

import br.com.fluxocaixa.core.infrastructure.persistence.entities.CategoriaEntity;
import io.swagger.v3.oas.annotations.media.Schema;
import java.util.UUID;

@Schema(name = "Category", description = "Categoria da empresa")
public record CategoryResponse(
        @Schema(requiredMode = REQUIRED) UUID id,
        @Schema(requiredMode = REQUIRED, example = "Vendas") String name,
        @Schema(requiredMode = REQUIRED) boolean active) {

    public static CategoryResponse de(CategoriaEntity c) {
        return new CategoryResponse(c.getId(), c.getNome(), c.isAtivo());
    }
}
