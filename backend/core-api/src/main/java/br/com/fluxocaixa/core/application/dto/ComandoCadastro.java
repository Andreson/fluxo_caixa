package br.com.fluxocaixa.core.application.dto;

import br.com.fluxocaixa.core.domain.model.PerfilAcesso;

public record ComandoCadastro(String nome, String nomeDeUsuario, String email, PerfilAcesso perfil) {

    @Override
    public String toString() {
        return "ComandoCadastro[" + perfil + "]";
    }
}
