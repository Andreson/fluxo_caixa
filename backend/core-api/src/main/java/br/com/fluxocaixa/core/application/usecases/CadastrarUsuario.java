package br.com.fluxocaixa.core.application.usecases;

import br.com.fluxocaixa.core.application.dto.ComandoCadastro;
import br.com.fluxocaixa.core.application.dto.SenhaGerada;
import br.com.fluxocaixa.core.application.dto.Usuario;
import br.com.fluxocaixa.core.application.dto.UsuarioAutenticado;
import br.com.fluxocaixa.core.domain.model.MotivoSenha;
import br.com.fluxocaixa.core.domain.services.GeradorDeSenha;
import br.com.fluxocaixa.core.infrastructure.audit.AuditoriaWriter;
import br.com.fluxocaixa.core.infrastructure.persistence.repositories.SenhaProvisoriaRepository;
import java.time.Clock;
import java.time.Instant;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Cadastra um usuário na empresa do autor. Se o banco falhar depois da criação, o usuário fica com uma
 * senha que ninguém conhece, e o Gerente gera outra pela lista.
 */
@Service
public class CadastrarUsuario {

    private final AutorizacaoGestao autorizacao;
    private final ProvedorUsuarios provedor;
    private final SenhaProvisoriaRepository senhas;
    private final AuditoriaWriter auditoria;
    private final TransactionTemplate transacao;
    private final Clock relogio;

    public CadastrarUsuario(
            AutorizacaoGestao autorizacao, ProvedorUsuarios provedor, SenhaProvisoriaRepository senhas,
            AuditoriaWriter auditoria, TransactionTemplate transacao, Clock relogio) {
        this.autorizacao = autorizacao;
        this.provedor = provedor;
        this.senhas = senhas;
        this.auditoria = auditoria;
        this.transacao = transacao;
        this.relogio = relogio;
    }

    public SenhaGerada executar(UsuarioAutenticado autor, ComandoCadastro comando) {
        return autorizacao.executar(autor, () -> {
            UUID empresaId = autor.empresaId();
            auditoria.usuario(empresaId, null, "CADASTRO_PEDIDO", autor.nome());
            String senha = GeradorDeSenha.gerar();
            UUID id = provedor.criar(empresaId, comando, senha);
            Instant expiraEm = transacao.execute(status -> {
                auditoria.usuario(empresaId, id, "CADASTRO", autor.nome());
                return senhas.registrar(id, empresaId, MotivoSenha.CADASTRO, autor.nome(), relogio.instant());
            });
            return new SenhaGerada(new Usuario(id, empresaId, comando.nome(), comando.nomeDeUsuario(),
                    comando.email(), comando.perfil(), true, true), senha, expiraEm);
        });
    }
}
