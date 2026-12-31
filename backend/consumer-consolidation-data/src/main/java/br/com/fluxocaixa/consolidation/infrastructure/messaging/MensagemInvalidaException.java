package br.com.fluxocaixa.consolidation.infrastructure.messaging;

/** A mensagem nunca poderá ser aplicada. O texto não inclui o conteúdo recebido. */
class MensagemInvalidaException extends RuntimeException {

    MensagemInvalidaException(String motivo) {
        super(motivo);
    }
}
