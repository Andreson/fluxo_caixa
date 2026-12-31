package br.com.fluxocaixa.core.infrastructure.identidade.model;

import com.fasterxml.jackson.annotation.JsonProperty;

public record TokenKeycloak(@JsonProperty("access_token") String valor, @JsonProperty("expires_in") long segundos) {

    @Override
    public String toString() {
        return "TokenKeycloak[" + segundos + " s]";
    }
}
