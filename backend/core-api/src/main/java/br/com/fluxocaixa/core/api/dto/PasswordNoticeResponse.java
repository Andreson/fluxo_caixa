package br.com.fluxocaixa.core.api.dto;

import static io.swagger.v3.oas.annotations.media.Schema.RequiredMode.REQUIRED;

import br.com.fluxocaixa.core.infrastructure.persistence.entities.SenhaProvisoriaEntity;
import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;

@Schema(name = "PasswordNotice", description = "Redefinição de senha ainda não confirmada pelo usuário")
public record PasswordNoticeResponse(
        @Schema(requiredMode = REQUIRED, description = "Nome de usuário do Gerente", example = "gerente.a")
        @JsonProperty("reset_by") String resetBy,
        @Schema(requiredMode = REQUIRED) @JsonProperty("reset_at") Instant resetAt) {

    public static PasswordNoticeResponse de(SenhaProvisoriaEntity s) {
        return new PasswordNoticeResponse(s.geradaPor(), s.geradaEm());
    }
}
