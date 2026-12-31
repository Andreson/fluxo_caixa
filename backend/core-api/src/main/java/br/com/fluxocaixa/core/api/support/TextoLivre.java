package br.com.fluxocaixa.core.api.support;

/** Caracteres de controle são recusados; o PostgreSQL não aceita NUL e responderia com erro interno. */
public final class TextoLivre {

    public static final String PADRAO = "^[^\\x00-\\x1F\\x7F]*$";
    public static final String MENSAGEM = "não pode conter caracteres de controle";

    private TextoLivre() {}
}
