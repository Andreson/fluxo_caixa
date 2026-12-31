package br.com.fluxocaixa.core.infrastructure.identidade.model;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Recorte de {@code UserRepresentation}. Os campos nulos não são enviados nem alterados. */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record UsuarioKeycloak(
        UUID id,
        String username,
        String firstName,
        String lastName,
        String email,
        Boolean enabled,
        Map<String, List<String>> attributes,
        List<String> requiredActions,
        List<String> groups,
        List<CredencialKeycloak> credentials) {

    public static UsuarioKeycloak situacao(boolean ativo) {
        return new UsuarioKeycloak(null, null, null, null, null, ativo, null, null, null, null);
    }

    @Override
    public String toString() {
        return "UsuarioKeycloak[" + id + "]";
    }
}
