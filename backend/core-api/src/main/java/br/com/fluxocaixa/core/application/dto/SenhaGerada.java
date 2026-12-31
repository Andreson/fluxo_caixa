package br.com.fluxocaixa.core.application.dto;

import java.time.Instant;

/** Única passagem da senha provisória até a resposta; não é guardada em lugar nenhum. */
public record SenhaGerada(Usuario usuario, String senha, Instant expiraEm) {

    @Override
    public String toString() {
        return "SenhaGerada[" + usuario + "]";
    }
}
