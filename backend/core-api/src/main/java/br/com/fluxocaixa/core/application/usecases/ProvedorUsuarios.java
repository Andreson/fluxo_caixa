package br.com.fluxocaixa.core.application.usecases;

import br.com.fluxocaixa.core.application.dto.ComandoCadastro;
import br.com.fluxocaixa.core.application.dto.Usuario;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Provedor de identidade. Toda operação pode lançar {@code ProvedorIndisponivelException}.
 * Quem chama é que confere a empresa e as permissões.
 */
public interface ProvedorUsuarios {

    Optional<Usuario> buscar(UUID id);

    /** @param ativos nulo traz todos */
    List<Usuario> listar(UUID empresaId, Boolean ativos, int primeiro, int maximo);

    /** Cria com perfil, empresa e senha provisória de uma só vez, para nunca existir um usuário incompleto. */
    UUID criar(UUID empresaId, ComandoCadastro comando, String senhaProvisoria);

    void alterarSituacao(UUID id, boolean ativo);

    /** A senha anterior deixa de valer, e o próximo acesso exige a troca. */
    void definirSenhaProvisoria(UUID id, String senha);

    void encerrarSessoes(UUID id);

    boolean existeOutroGerenteAtivo(UUID empresaId, UUID exceto);
}
