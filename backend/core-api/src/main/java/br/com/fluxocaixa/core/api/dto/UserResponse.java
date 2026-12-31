package br.com.fluxocaixa.core.api.dto;

import static io.swagger.v3.oas.annotations.media.Schema.RequiredMode.REQUIRED;

import br.com.fluxocaixa.core.application.dto.Usuario;
import br.com.fluxocaixa.core.domain.model.PerfilAcesso;
import br.com.fluxocaixa.core.domain.model.SituacaoUsuario;
import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;
import java.util.UUID;

@Schema(name = "User", description = "Usuário da empresa")
public record UserResponse(
        @Schema(requiredMode = REQUIRED) UUID id,
        @Schema(requiredMode = REQUIRED, example = "Maria Silva") String name,
        @Schema(requiredMode = REQUIRED, example = "maria.silva") String username,
        @Schema(requiredMode = REQUIRED, example = "maria@empresa.com.br") String email,
        @Schema(requiredMode = REQUIRED) PerfilAcesso role,
        @Schema(requiredMode = REQUIRED) SituacaoUsuario status,
        @Schema(requiredMode = REQUIRED, description = "Ainda não criou a própria senha")
        @JsonProperty("password_change_pending") boolean passwordChangePending) {

    public static UserResponse de(Usuario u) {
        return new UserResponse(u.id(), u.nome(), u.nomeDeUsuario(), u.email() == null ? "" : u.email(), u.perfil(),
                u.ativo() ? SituacaoUsuario.ATIVO : SituacaoUsuario.DESABILITADO, u.trocaPendente());
    }
}
