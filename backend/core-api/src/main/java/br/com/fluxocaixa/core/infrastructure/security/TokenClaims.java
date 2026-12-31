package br.com.fluxocaixa.core.infrastructure.security;

import br.com.fluxocaixa.core.application.dto.UsuarioAutenticado;
import java.util.List;
import java.util.UUID;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.jwt.Jwt;

/** Leitura das claims do token já verificado. */
public final class TokenClaims {

    static final String EMPRESA = "empresa_id";
    static final String OPERADOR = "OPERADOR";
    static final String GERENTE = "GERENTE";
    private static final List<String> PERFIS = List.of(OPERADOR, GERENTE);

    private TokenClaims() {}

    static List<GrantedAuthority> perfis(Jwt token) {
        return roles(token).stream()
                .filter(PERFIS::contains)
                .<GrantedAuthority>map(perfil -> new SimpleGrantedAuthority("ROLE_" + perfil))
                .toList();
    }

    public static UsuarioAutenticado usuario(Jwt token) {
        String nome = token.getClaimAsString("preferred_username");
        return new UsuarioAutenticado(
                UUID.fromString(token.getClaimAsString(EMPRESA)),
                nome != null ? nome : token.getSubject(),
                roles(token).contains(GERENTE),
                identificador(token.getSubject()));
    }

    private static UUID identificador(String sub) {
        try {
            return sub == null ? null : UUID.fromString(sub);
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    private static List<String> roles(Jwt token) {
        List<String> roles = token.getClaimAsStringList("roles");
        return roles == null ? List.of() : roles;
    }
}
