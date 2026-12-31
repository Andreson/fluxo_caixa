package br.com.fluxocaixa.core.infrastructure.identidade.model;

public record CredencialKeycloak(String type, String value, boolean temporary) {

    public static CredencialKeycloak provisoria(String senha) {
        return new CredencialKeycloak("password", senha, true);
    }

    @Override
    public String toString() {
        return "CredencialKeycloak[" + type + "]";
    }
}
