package br.com.fluxocaixa.core.application.usecases;

import br.com.fluxocaixa.core.application.dto.Usuario;
import br.com.fluxocaixa.core.application.dto.UsuarioAutenticado;
import br.com.fluxocaixa.core.application.exceptions.GestaoRecusadaException;
import br.com.fluxocaixa.core.domain.model.PerfilAcesso;
import br.com.fluxocaixa.core.infrastructure.audit.AuditoriaWriter;
import br.com.fluxocaixa.core.infrastructure.persistence.repositories.SenhaProvisoriaRepository;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/** Desabilita e reabilita. Repetir a operação na mesma situação não tem efeito. */
@Service
public class AlterarSituacaoUsuario {

    private final AutorizacaoGestao autorizacao;
    private final ProvedorUsuarios provedor;
    private final SenhaProvisoriaRepository senhas;
    private final AuditoriaWriter auditoria;
    private final TransactionTemplate transacao;

    public AlterarSituacaoUsuario(
            AutorizacaoGestao autorizacao, ProvedorUsuarios provedor, SenhaProvisoriaRepository senhas,
            AuditoriaWriter auditoria, TransactionTemplate transacao) {
        this.autorizacao = autorizacao;
        this.provedor = provedor;
        this.senhas = senhas;
        this.auditoria = auditoria;
        this.transacao = transacao;
    }

    public Usuario desabilitar(UsuarioAutenticado autor, UUID id) {
        return autorizacao.executar(autor, () -> {
            if (id.equals(autor.id())) {
                throw GestaoRecusadaException.proprioUsuario();
            }
            Usuario alvo = autorizacao.alvo(autor, id);
            if (!alvo.ativo()) {
                return alvo;
            }
            auditoria.usuario(autor.empresaId(), id, "DESABILITACAO_PEDIDA", autor.nome());
            return transacao.execute(status -> {
                // Um pedido por vez na empresa: dois Gerentes não podem se desabilitar ao mesmo tempo.
                senhas.bloquearGestao(autor.empresaId());
                autorizacao.conferirAutor(autor);
                if (alvo.perfil() == PerfilAcesso.GERENTE
                        && !provedor.existeOutroGerenteAtivo(autor.empresaId(), id)) {
                    throw GestaoRecusadaException.ultimoGerente();
                }
                provedor.alterarSituacao(id, false);
                provedor.encerrarSessoes(id);
                auditoria.usuario(autor.empresaId(), id, "DESABILITACAO", autor.nome());
                return alvo.comAtivo(false);
            });
        });
    }

    public Usuario reabilitar(UsuarioAutenticado autor, UUID id) {
        return autorizacao.executar(autor, () -> {
            Usuario alvo = autorizacao.alvo(autor, id);
            if (alvo.ativo()) {
                return alvo;
            }
            auditoria.usuario(autor.empresaId(), id, "REABILITACAO_PEDIDA", autor.nome());
            provedor.alterarSituacao(id, true);
            auditoria.usuario(autor.empresaId(), id, "REABILITACAO", autor.nome());
            return alvo.comAtivo(true);
        });
    }
}
