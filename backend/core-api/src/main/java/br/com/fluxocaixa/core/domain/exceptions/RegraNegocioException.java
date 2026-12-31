package br.com.fluxocaixa.core.domain.exceptions;

/** Solicitação bem formada que viola uma regra de negócio. A mensagem é exibida ao usuário. */
public class RegraNegocioException extends RuntimeException {

    private final String codigo;

    public RegraNegocioException(String codigo, String mensagem) {
        super(mensagem);
        this.codigo = codigo;
    }

    public String codigo() {
        return codigo;
    }
}
