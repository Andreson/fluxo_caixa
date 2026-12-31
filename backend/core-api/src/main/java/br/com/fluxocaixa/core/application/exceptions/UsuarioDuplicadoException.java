package br.com.fluxocaixa.core.application.exceptions;

/** O campo segue o nome usado na API, para a tela indicar o que corrigir. */
public class UsuarioDuplicadoException extends RuntimeException {

    private final String campo;

    private UsuarioDuplicadoException(String campo, String mensagem) {
        super(mensagem);
        this.campo = campo;
    }

    public static UsuarioDuplicadoException nomeDeUsuario() {
        return new UsuarioDuplicadoException("username", "Este nome de usuário já está em uso.");
    }

    public static UsuarioDuplicadoException email() {
        return new UsuarioDuplicadoException("email", "Este e-mail já está em uso.");
    }

    public String campo() {
        return campo;
    }
}
