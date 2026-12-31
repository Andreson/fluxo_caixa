package br.com.fluxocaixa.core.application.usecases;

import br.com.fluxocaixa.core.application.dto.UsuarioAutenticado;
import br.com.fluxocaixa.core.application.exceptions.CategoriaDuplicadaException;
import br.com.fluxocaixa.core.application.exceptions.EmpresaIndisponivelException;
import br.com.fluxocaixa.core.application.exceptions.NaoEncontradoException;
import br.com.fluxocaixa.core.infrastructure.audit.AuditoriaWriter;
import br.com.fluxocaixa.core.infrastructure.persistence.entities.CategoriaEntity;
import br.com.fluxocaixa.core.infrastructure.persistence.repositories.CategoriaRepository;
import br.com.fluxocaixa.core.infrastructure.persistence.repositories.EmpresaRepository;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Cria e inativa categorias. Não há exclusão nem renomeação (FR-025). */
@Service
public class ManterCategorias {

    private final EmpresaRepository empresas;
    private final CategoriaRepository categorias;
    private final AuditoriaWriter auditoria;

    public ManterCategorias(
            EmpresaRepository empresas, CategoriaRepository categorias, AuditoriaWriter auditoria) {
        this.empresas = empresas;
        this.categorias = categorias;
        this.auditoria = auditoria;
    }

    @Transactional
    public CategoriaEntity criar(UsuarioAutenticado usuario, String nome) {
        exigirEmpresaAtiva(usuario);
        UUID id = UUID.randomUUID();
        // O índice único decide, inclusive entre criações simultâneas.
        if (categorias.inserirSeNomeLivre(id, usuario.empresaId(), nome.strip()) == 0) {
            throw new CategoriaDuplicadaException();
        }
        auditoria.categoriaCriada(usuario.empresaId(), id, usuario.nome());
        return categorias.findByIdAndEmpresaId(id, usuario.empresaId()).orElseThrow();
    }

    /** Repetir não tem efeito. */
    @Transactional
    public void inativar(UsuarioAutenticado usuario, UUID id) {
        exigirEmpresaAtiva(usuario);
        if (categorias.inativar(id, usuario.empresaId()) == 1) {
            auditoria.categoriaInativada(usuario.empresaId(), id, usuario.nome());
        } else if (categorias.findByIdAndEmpresaId(id, usuario.empresaId()).isEmpty()) {
            throw new NaoEncontradoException("Categoria não encontrada.");
        }
    }

    private void exigirEmpresaAtiva(UsuarioAutenticado usuario) {
        empresas.findByIdAndAtivoTrue(usuario.empresaId()).orElseThrow(EmpresaIndisponivelException::new);
    }
}
