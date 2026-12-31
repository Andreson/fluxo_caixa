package br.com.fluxocaixa.core.api;

/** Caracteres de controle são recusados; o PostgreSQL não aceita NUL e responderia com erro interno. */
final class TextoLivre {

    static final String PADRAO = "^[^\\x00-\\x1F\\x7F]*$";
    static final String MENSAGEM = "não pode conter caracteres de controle";

    private TextoLivre() {}
}
