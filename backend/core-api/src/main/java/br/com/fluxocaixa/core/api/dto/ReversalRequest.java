package br.com.fluxocaixa.core.api.dto;

import br.com.fluxocaixa.core.api.support.TextoLivre;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

@Schema(description = "Motivo do estorno")
public record ReversalRequest(
        @Schema(example = "Valor digitado errado")
        @NotBlank @Size(max = 200) @Pattern(regexp = TextoLivre.PADRAO, message = TextoLivre.MENSAGEM)
        String reason) {}
