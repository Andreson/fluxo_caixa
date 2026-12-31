package br.com.fluxocaixa.reports.domain.exceptions;

public class ConsultaInvalidaException extends RuntimeException {

    public ConsultaInvalidaException(String mensagem) {
        super(mensagem);
    }
}
