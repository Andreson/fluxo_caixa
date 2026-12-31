package br.com.fluxocaixa.reports.application.dto;

import java.net.URI;
import java.time.Instant;

/** Quem tiver o endereço abre o arquivo até o vencimento; por isso ele nunca vai para log. */
public record LinkTemporario(URI endereco, Instant expiraEm) {

    @Override
    public String toString() {
        return "LinkTemporario[expiraEm=" + expiraEm + "]";
    }
}
