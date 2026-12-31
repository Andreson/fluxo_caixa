package br.com.fluxocaixa.core.application.usecases;

import br.com.fluxocaixa.core.application.dto.UsuarioAutenticado;
import br.com.fluxocaixa.core.infrastructure.persistence.entities.SenhaProvisoriaEntity;
import br.com.fluxocaixa.core.infrastructure.persistence.repositories.SenhaProvisoriaRepository;
import java.time.Clock;
import java.util.Optional;
import org.springframework.stereotype.Service;

/** Conta ao usuário que um Gerente redefiniu a senha dele. Não depende do provedor de identidade. */
@Service
public class AvisoDeSenha {

    private final SenhaProvisoriaRepository senhas;
    private final Clock relogio;

    public AvisoDeSenha(SenhaProvisoriaRepository senhas, Clock relogio) {
        this.senhas = senhas;
        this.relogio = relogio;
    }

    /** A redefinição mais recente ainda não confirmada. */
    public Optional<SenhaProvisoriaEntity> consultar(UsuarioAutenticado usuario) {
        return usuario.id() == null ? Optional.empty() : senhas.avisoNaoLido(usuario.id());
    }

    public void confirmar(UsuarioAutenticado usuario) {
        if (usuario.id() != null) {
            senhas.confirmarAvisos(usuario.id(), relogio.instant());
        }
    }
}
