package br.com.fluxocaixa.reports.infrastructure.security;

import br.com.fluxocaixa.reports.infrastructure.security.model.SegurancaProperties;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.jwk.source.JWKSource;
import com.nimbusds.jose.jwk.source.JWKSourceBuilder;
import com.nimbusds.jose.proc.JWSVerificationKeySelector;
import com.nimbusds.jose.proc.SecurityContext;
import com.nimbusds.jose.util.DefaultResourceRetriever;
import com.nimbusds.jwt.proc.DefaultJWTProcessor;
import java.net.MalformedURLException;
import java.net.URI;
import java.time.Duration;
import java.util.List;
import java.util.UUID;
import java.util.function.Predicate;
import javax.net.ssl.SSLSocketFactory;
import org.springframework.boot.ssl.SslBundles;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator;
import org.springframework.security.oauth2.jwt.JwtClaimNames;
import org.springframework.security.oauth2.jwt.JwtClaimValidator;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtValidators;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.util.StringUtils;

/** Verificação do JWS: só RS256, com emissor, audiência, validade e empresa obrigatórios (D13). */
@Configuration
class JwtConfig {

    private static final int TIMEOUT_MS = 2_000;
    private static final int TAMANHO_MAXIMO_JWKS = 100_000;
    private static final Duration TOLERANCIA_IDP_FORA = Duration.ofHours(4);

    @Bean
    JwtDecoder jwtDecoder(SegurancaProperties props, SslBundles bundles) throws MalformedURLException {
        SSLSocketFactory ssl = StringUtils.hasText(props.sslBundle())
                ? bundles.getBundle(props.sslBundle()).createSslContext().getSocketFactory()
                : null;
        // As chaves em cache mantêm os relatórios disponíveis se o provedor de identidade cair.
        JWKSource<SecurityContext> chaves = JWKSourceBuilder.create(
                        URI.create(props.jwksUri()).toURL(),
                        new DefaultResourceRetriever(TIMEOUT_MS, TIMEOUT_MS, TAMANHO_MAXIMO_JWKS, true, ssl))
                .outageTolerant(TOLERANCIA_IDP_FORA.toMillis())
                .build();

        DefaultJWTProcessor<SecurityContext> processador = new DefaultJWTProcessor<>();
        processador.setJWSKeySelector(new JWSVerificationKeySelector<>(JWSAlgorithm.RS256, chaves));
        processador.setJWTClaimsSetVerifier((claims, contexto) -> {}); // feito pelos validadores abaixo

        NimbusJwtDecoder decoder = new NimbusJwtDecoder(processador);
        decoder.setJwtValidator(new DelegatingOAuth2TokenValidator<>(
                JwtValidators.createDefaultWithIssuer(props.emissor()),
                new JwtClaimValidator<Object>(JwtClaimNames.EXP, exp -> exp != null),
                new JwtClaimValidator<List<String>>(
                        JwtClaimNames.AUD, aud -> aud != null && aud.contains(props.audiencia())),
                new JwtClaimValidator<Object>(TokenClaims.EMPRESA, ehUuid())));
        return decoder;
    }

    private static Predicate<Object> ehUuid() {
        return valor -> {
            try {
                return valor instanceof String texto && UUID.fromString(texto).toString().equalsIgnoreCase(texto);
            } catch (IllegalArgumentException e) {
                return false;
            }
        };
    }
}
