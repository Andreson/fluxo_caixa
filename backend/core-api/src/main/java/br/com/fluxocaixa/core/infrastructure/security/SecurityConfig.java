package br.com.fluxocaixa.core.infrastructure.security;

import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationConverter;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.web.servlet.HandlerExceptionResolver;

/** Toda rota exige token com perfil reconhecido, exceto a documentação e os probes da porta interna. */
@Configuration
class SecurityConfig {

    @Bean
    SecurityFilterChain segurancaHttp(
            HttpSecurity http, @Qualifier("handlerExceptionResolver") HandlerExceptionResolver erros)
            throws Exception {
        JwtAuthenticationConverter conversor = new JwtAuthenticationConverter();
        conversor.setJwtGrantedAuthoritiesConverter(TokenClaims::perfis);
        return http
                .csrf(AbstractHttpConfigurer::disable) // sem cookies: a credencial vai no header
                .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(rotas -> rotas
                        .requestMatchers("/v3/api-docs/**", "/v3/api-docs.yaml", "/swagger-ui/**", "/swagger-ui.html")
                        .permitAll()
                        .requestMatchers("/actuator/**").permitAll()
                        .requestMatchers(HttpMethod.POST, "/v1/transactions/*/reverse").hasRole(TokenClaims.GERENTE)
                        .requestMatchers("/v1/users/**").hasRole(TokenClaims.GERENTE)
                        .anyRequest().hasAnyRole(TokenClaims.OPERADOR, TokenClaims.GERENTE))
                .oauth2ResourceServer(oauth -> oauth
                        .jwt(jwt -> jwt.jwtAuthenticationConverter(conversor))
                        .authenticationEntryPoint((req, res, e) -> erros.resolveException(req, res, null, e))
                        .accessDeniedHandler((req, res, e) -> erros.resolveException(req, res, null, e)))
                .exceptionHandling(e -> e
                        .authenticationEntryPoint((req, res, erro) -> erros.resolveException(req, res, null, erro))
                        .accessDeniedHandler((req, res, erro) -> erros.resolveException(req, res, null, erro)))
                .build();
    }
}
