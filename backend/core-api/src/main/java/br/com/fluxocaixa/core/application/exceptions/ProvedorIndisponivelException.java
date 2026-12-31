package br.com.fluxocaixa.core.application.exceptions;

/** O provedor de identidade não respondeu a tempo ou não está configurado. Só afeta a gestão de usuários. */
public class ProvedorIndisponivelException extends RuntimeException {

    public ProvedorIndisponivelException() {
        super("Gestão de usuários indisponível");
    }
}
