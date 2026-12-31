package br.com.fluxocaixa.core.api.dto;

import static io.swagger.v3.oas.annotations.media.Schema.RequiredMode.REQUIRED;

import br.com.fluxocaixa.core.application.dto.SenhaGerada;
import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;

@Schema(name = "UserCreated", description = "Usuário criado, com a senha provisória, que não é exibida de novo")
public record UserCreatedResponse(
        @Schema(requiredMode = REQUIRED) UserResponse user,
        @Schema(requiredMode = REQUIRED) @JsonProperty("temporary_password") String temporaryPassword,
        @Schema(requiredMode = REQUIRED, description = "72 horas após o cadastro")
        @JsonProperty("expires_at") Instant expiresAt) {

    public static UserCreatedResponse de(SenhaGerada g) {
        return new UserCreatedResponse(UserResponse.de(g.usuario()), g.senha(), g.expiraEm());
    }
}
