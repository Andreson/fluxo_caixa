package br.com.fluxocaixa.core.domain.model;

public enum TipoLancamento {
    ENTRADA,
    SAIDA;

    public TipoLancamento inverso() {
        return this == ENTRADA ? SAIDA : ENTRADA;
    }
}
