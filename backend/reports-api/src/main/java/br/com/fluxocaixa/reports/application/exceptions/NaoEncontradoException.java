package br.com.fluxocaixa.reports.application.exceptions;

/** Inexistente ou de outra empresa: a resposta é a mesma, para não revelar que existe. */
public class NaoEncontradoException extends RuntimeException {

    public NaoEncontradoException(String mensagem) {
        super(mensagem);
    }
}
