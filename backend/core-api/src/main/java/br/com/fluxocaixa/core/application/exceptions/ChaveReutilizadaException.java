package br.com.fluxocaixa.core.application.exceptions;

/** A chave de idempotência já foi usada com dados diferentes. */
public class ChaveReutilizadaException extends RuntimeException {

    public ChaveReutilizadaException() {
        super("A Idempotency-Key já foi usada com dados diferentes.");
    }
}
