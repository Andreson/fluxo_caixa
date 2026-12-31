package br.com.fluxocaixa.core.application.usecases;

import br.com.fluxocaixa.core.application.dto.Usuario;
import br.com.fluxocaixa.core.application.dto.UsuarioAutenticado;
import br.com.fluxocaixa.core.application.exceptions.EmpresaIndisponivelException;
import br.com.fluxocaixa.core.application.exceptions.NaoEncontradoException;
import br.com.fluxocaixa.core.application.exceptions.ProvedorIndisponivelException;
import br.com.fluxocaixa.core.domain.model.PerfilAcesso;
import br.com.fluxocaixa.core.infrastructure.persistence.repositories.EmpresaRepository;
import java.util.UUID;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Component;

/** Regras comuns a toda operação de gestão: quem pode fazer, sobre quem e quantas ao mesmo tempo. */
@Component
public class AutorizacaoGestao {

    private static final int SIMULTANEAS = 2;
    private static final long ESPERA_SEGUNDOS = 2;

    private final EmpresaRepository empresas;
    private final ProvedorUsuarios provedor;
    // Um provedor lento não pode ocupar as conexões e as threads usadas pelo registro de lançamentos.
    private final Semaphore vagas = new Semaphore(SIMULTANEAS);

    public AutorizacaoGestao(EmpresaRepository empresas, ProvedorUsuarios provedor) {
        this.empresas = empresas;
        this.provedor = provedor;
    }

    <T> T executar(UsuarioAutenticado autor, Supplier<T> operacao) {
        empresas.findByIdAndAtivoTrue(autor.empresaId()).orElseThrow(EmpresaIndisponivelException::new);
        ocuparVaga();
        try {
            conferirAutor(autor);
            return operacao.get();
        } finally {
            vagas.release();
        }
    }

    /** O token vale por alguns minutos após a desabilitação; por isso o provedor é consultado de novo. */
    void conferirAutor(UsuarioAutenticado autor) {
        if (autor.id() == null || provedor.buscar(autor.id())
                .filter(u -> u.ativo() && u.perfil() == PerfilAcesso.GERENTE && u.empresaId().equals(autor.empresaId()))
                .isEmpty()) {
            throw new AccessDeniedException("O autor não é mais Gerente ativo da empresa");
        }
    }

    /** Usuário de outra empresa é tratado como inexistente. */
    Usuario alvo(UsuarioAutenticado autor, UUID id) {
        return provedor.buscar(id)
                .filter(u -> u.empresaId().equals(autor.empresaId()))
                .orElseThrow(() -> new NaoEncontradoException("Usuário não encontrado."));
    }

    private void ocuparVaga() {
        try {
            if (vagas.tryAcquire(ESPERA_SEGUNDOS, TimeUnit.SECONDS)) {
                return;
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        throw new ProvedorIndisponivelException();
    }
}
