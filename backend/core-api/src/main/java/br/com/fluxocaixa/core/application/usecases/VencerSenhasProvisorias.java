package br.com.fluxocaixa.core.application.usecases;

import br.com.fluxocaixa.core.application.dto.Usuario;
import br.com.fluxocaixa.core.domain.services.GeradorDeSenha;
import br.com.fluxocaixa.core.infrastructure.audit.AuditoriaWriter;
import br.com.fluxocaixa.core.infrastructure.persistence.entities.SenhaProvisoriaEntity;
import br.com.fluxocaixa.core.infrastructure.persistence.repositories.SenhaProvisoriaRepository;
import java.time.Clock;
import java.time.Duration;
import java.util.Optional;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** O provedor não vence senha provisória; aqui ela é trocada por outra, que ninguém conhece. */
@Service
public class VencerSenhasProvisorias {

    /** Antecipa o intervalo entre as execuções, para a senha nunca passar das 72 horas. */
    public static final Duration INTERVALO = Duration.ofMinutes(5);

    private static final String ROTINA = "sistema";

    private final ProvedorUsuarios provedor;
    private final SenhaProvisoriaRepository senhas;
    private final AuditoriaWriter auditoria;
    private final Clock relogio;

    public VencerSenhasProvisorias(
            ProvedorUsuarios provedor, SenhaProvisoriaRepository senhas, AuditoriaWriter auditoria, Clock relogio) {
        this.provedor = provedor;
        this.senhas = senhas;
        this.auditoria = auditoria;
        this.relogio = relogio;
    }

    /** @return falso quando não há mais nada a vencer; outra instância pula a linha que esta reservou */
    @Transactional
    public boolean processarProxima() {
        Optional<SenhaProvisoriaEntity> proxima = senhas.reservarVencida(relogio.instant().plus(INTERVALO));
        proxima.ifPresent(this::vencer);
        return proxima.isPresent();
    }

    private void vencer(SenhaProvisoriaEntity senha) {
        Optional<Usuario> usuario = provedor.buscar(senha.usuarioId());
        if (usuario.isPresent() && !usuario.get().trocaPendente()) {
            senhas.marcarUsada(senha.id());
            return;
        }
        // Usuário apagado direto no provedor: não há o que trocar.
        usuario.ifPresent(u -> provedor.definirSenhaProvisoria(u.id(), GeradorDeSenha.gerar()));
        senhas.marcarExpirada(senha.id());
        auditoria.usuario(senha.empresaId(), senha.usuarioId(), "SENHA_EXPIRADA", ROTINA);
    }
}
