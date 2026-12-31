package br.com.fluxocaixa.core.application.usecases;

import br.com.fluxocaixa.core.application.dto.SenhaGerada;
import br.com.fluxocaixa.core.application.dto.Usuario;
import br.com.fluxocaixa.core.application.dto.UsuarioAutenticado;
import br.com.fluxocaixa.core.application.exceptions.GestaoRecusadaException;
import br.com.fluxocaixa.core.domain.model.MotivoSenha;
import br.com.fluxocaixa.core.domain.services.GeradorDeSenha;
import br.com.fluxocaixa.core.infrastructure.audit.AuditoriaWriter;
import br.com.fluxocaixa.core.infrastructure.persistence.repositories.SenhaProvisoriaRepository;
import java.time.Clock;
import java.time.Instant;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/** Substitui a senha de um usuário ativo. A nova só é devolvida se as sessões abertas forem encerradas. */
@Service
public class GerarSenhaProvisoria {

    private final AutorizacaoGestao autorizacao;
    private final ProvedorUsuarios provedor;
    private final SenhaProvisoriaRepository senhas;
    private final AuditoriaWriter auditoria;
    private final TransactionTemplate transacao;
    private final Clock relogio;

    public GerarSenhaProvisoria(
            AutorizacaoGestao autorizacao, ProvedorUsuarios provedor, SenhaProvisoriaRepository senhas,
            AuditoriaWriter auditoria, TransactionTemplate transacao, Clock relogio) {
        this.autorizacao = autorizacao;
        this.provedor = provedor;
        this.senhas = senhas;
        this.auditoria = auditoria;
        this.transacao = transacao;
        this.relogio = relogio;
    }

    public SenhaGerada executar(UsuarioAutenticado autor, UUID id) {
        return autorizacao.executar(autor, () -> {
            if (id.equals(autor.id())) {
                throw GestaoRecusadaException.proprioUsuario();
            }
            Usuario alvo = autorizacao.alvo(autor, id);
            if (!alvo.ativo()) {
                throw GestaoRecusadaException.usuarioDesabilitado();
            }
            auditoria.usuario(autor.empresaId(), id, "SENHA_PEDIDA", autor.nome());
            String senha = GeradorDeSenha.gerar();
            // O registro vem antes: ele espera a rotina de vencimento, que poderia trocar a senha nova.
            Instant expiraEm = transacao.execute(status -> {
                Instant prazo = senhas.registrar(
                        id, autor.empresaId(), MotivoSenha.REDEFINICAO, autor.nome(), relogio.instant());
                provedor.definirSenhaProvisoria(id, senha);
                provedor.encerrarSessoes(id);
                auditoria.usuario(autor.empresaId(), id, "SENHA_GERADA", autor.nome());
                return prazo;
            });
            return new SenhaGerada(alvo, senha, expiraEm);
        });
    }
}
