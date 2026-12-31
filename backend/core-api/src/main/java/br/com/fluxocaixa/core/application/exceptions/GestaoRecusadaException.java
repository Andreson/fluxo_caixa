package br.com.fluxocaixa.core.application.exceptions;

/** Operação válida que o estado atual não permite. A mensagem é exibida ao Gerente. */
public class GestaoRecusadaException extends RuntimeException {

    private final String codigo;

    private GestaoRecusadaException(String codigo, String mensagem) {
        super(mensagem);
        this.codigo = codigo;
    }

    public static GestaoRecusadaException proprioUsuario() {
        return new GestaoRecusadaException("proprio-usuario", "Você não pode fazer esta operação no seu próprio usuário.");
    }

    public static GestaoRecusadaException ultimoGerente() {
        return new GestaoRecusadaException("ultimo-gerente", "A empresa precisa manter ao menos um Gerente ativo.");
    }

    public static GestaoRecusadaException usuarioDesabilitado() {
        return new GestaoRecusadaException("usuario-desabilitado",
                "O usuário está desabilitado. Reabilite-o antes de gerar uma senha.");
    }

    public String codigo() {
        return codigo;
    }
}
