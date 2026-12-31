package br.com.fluxocaixa.core.application.dto;

import br.com.fluxocaixa.core.domain.model.PerfilAcesso;
import java.util.UUID;

/** Usuário como está no provedor de identidade, a única fonte destes dados. */
public record Usuario(
        UUID id,
        UUID empresaId,
        String nome,
        String nomeDeUsuario,
        String email,
        PerfilAcesso perfil,
        boolean ativo,
        boolean trocaPendente) {

    public Usuario comAtivo(boolean novo) {
        return new Usuario(id, empresaId, nome, nomeDeUsuario, email, perfil, novo, trocaPendente);
    }

    /** Dados pessoais ficam fora de qualquer log. */
    @Override
    public String toString() {
        return "Usuario[" + id + "]";
    }
}
