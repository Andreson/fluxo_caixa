package br.com.fluxocaixa.core.api.dto;

import static io.swagger.v3.oas.annotations.media.Schema.RequiredMode.REQUIRED;

import br.com.fluxocaixa.core.application.dto.ComandoCadastro;
import br.com.fluxocaixa.core.domain.model.PerfilAcesso;
import com.fasterxml.jackson.annotation.JsonAnySetter;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

@Schema(name = "UserRequest", description = "Novo usuário da empresa de quem cadastra; a empresa não é aceita aqui")
public record UserRequest(
        @Schema(requiredMode = REQUIRED, example = "Maria Silva", minLength = 2, maxLength = 100)
        @NotNull @Pattern(regexp = NOME, message = "use de 2 a 100 caracteres, sem símbolos como < > & ( ) /")
        String name,
        @Schema(requiredMode = REQUIRED, description = "Único no sistema; não muda depois", example = "maria.silva")
        @NotNull @Pattern(regexp = "[a-z0-9._-]{3,50}",
                message = "use de 3 a 50 letras minúsculas sem acento, números, ponto, hífen ou sublinhado")
        String username,
        @Schema(requiredMode = REQUIRED, description = "Único no sistema", example = "maria@empresa.com.br")
        @NotNull @Size(max = 254) @Email(regexp = ".+@.+\\..+", message = "informe um e-mail válido")
        String email,
        @Schema(requiredMode = REQUIRED, description = "Perfil de acesso") @NotNull
        PerfilAcesso role) {

    /** Os símbolos recusados são os mesmos do provedor de identidade. */
    private static final String NOME = "(?=\\S)[^\\p{Cntrl}<>&\"$%!#?§;*~/\\\\|^=\\[\\]{}()]{2,100}(?<=\\S)";

    /** Um campo desconhecido, como a empresa, é recusado em vez de ignorado. */
    @JsonAnySetter
    void recusar(String campo, Object valor) {
        throw new IllegalArgumentException("campo desconhecido");
    }

    public ComandoCadastro comando() {
        return new ComandoCadastro(name, username, email, role);
    }

    @Override
    public String toString() {
        return "UserRequest[" + role + "]";
    }
}
