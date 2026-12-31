package br.com.fluxocaixa.consolidation.infrastructure.messaging.exceptions;

/** A mensagem nunca poderá ser aplicada. O texto não inclui o conteúdo recebido. */
public class MensagemInvalidaException extends RuntimeException {

    public MensagemInvalidaException(String motivo) {
        super(motivo);
    }
}
