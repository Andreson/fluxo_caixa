package br.com.fluxocaixa.core.infrastructure.identidade.model;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * @param adminUrl API administrativa do realm; vazio deixa só a gestão de usuários indisponível
 * @param sslBundle CA desse endereço, que pode ser interno; vazio usa as do Java
 */
@ConfigurationProperties("app.identidade")
public record IdentidadeProperties(String adminUrl, String cliente, String segredo, String sslBundle) {

    @Override
    public String toString() {
        return "IdentidadeProperties[" + adminUrl + ", " + cliente + "]";
    }
}
