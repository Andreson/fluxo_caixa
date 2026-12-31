package br.com.fluxocaixa.core.application.usecases;

import br.com.fluxocaixa.core.application.dto.UsuarioAutenticado;
import br.com.fluxocaixa.core.infrastructure.persistence.entities.LancamentoEntity;
import br.com.fluxocaixa.core.infrastructure.persistence.repositories.LancamentoRepository;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Slice;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Registros dos últimos 7 dias: os próprios para o Operador, os da empresa para o Gerente. */
@Service
public class ListarLancamentosRecentes {

    private static final Duration JANELA = Duration.ofDays(7);

    private final LancamentoRepository lancamentos;
    private final Clock relogio;

    public ListarLancamentosRecentes(LancamentoRepository lancamentos, Clock relogio) {
        this.lancamentos = lancamentos;
        this.relogio = relogio;
    }

    @Transactional(readOnly = true)
    public Slice<LancamentoEntity> executar(UsuarioAutenticado usuario, int pagina, int tamanho) {
        Instant desde = relogio.instant().minus(JANELA);
        PageRequest paginacao = PageRequest.of(pagina, tamanho);
        return usuario.gerente()
                ? lancamentos.findByEmpresaIdAndCriadoEmGreaterThanEqualOrderByCriadoEmDescSequenciaDesc(
                        usuario.empresaId(), desde, paginacao)
                : lancamentos.findByEmpresaIdAndCriadoPorAndCriadoEmGreaterThanEqualOrderByCriadoEmDescSequenciaDesc(
                        usuario.empresaId(), usuario.nome(), desde, paginacao);
    }
}
