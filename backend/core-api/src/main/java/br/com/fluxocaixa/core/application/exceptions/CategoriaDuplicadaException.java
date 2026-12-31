package br.com.fluxocaixa.core.application.exceptions;

public class CategoriaDuplicadaException extends RuntimeException {

    public CategoriaDuplicadaException() {
        super("Já existe uma categoria com esse nome, ativa ou inativa.");
    }
}
