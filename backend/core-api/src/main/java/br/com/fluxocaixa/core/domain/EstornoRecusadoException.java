package br.com.fluxocaixa.core.domain;

/** O estado do lançamento original não permite estorno. */
public class EstornoRecusadoException extends RuntimeException {

    public EstornoRecusadoException(String mensagem) {
        super(mensagem);
    }
}
