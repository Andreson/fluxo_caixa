package br.com.fluxocaixa.core.application.exceptions;

/** Recurso inexistente ou de outra empresa; a resposta não distingue os casos. */
public class NaoEncontradoException extends RuntimeException {

    public NaoEncontradoException(String mensagem) {
        super(mensagem);
    }
}
