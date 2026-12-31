package br.com.fluxocaixa.core.infrastructure.persistence.repositories;

import br.com.fluxocaixa.core.infrastructure.persistence.entities.LancamentoEntity;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Slice;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.repository.Repository;

/** Sem operações de exclusão: lançamentos são imutáveis. */
public interface LancamentoRepository extends Repository<LancamentoEntity, UUID> {

    LancamentoEntity save(LancamentoEntity lancamento);

    @EntityGraph(attributePaths = {"categoria", "meioPagamento"})
    Optional<LancamentoEntity> findByIdAndEmpresaId(UUID id, UUID empresaId);

    @EntityGraph(attributePaths = {"categoria", "meioPagamento"})
    Optional<LancamentoEntity> findByEmpresaIdAndChaveIdempotencia(UUID empresaId, String chaveIdempotencia);

    @EntityGraph(attributePaths = {"categoria", "meioPagamento"})
    Slice<LancamentoEntity> findByEmpresaIdAndCriadoEmGreaterThanEqualOrderByCriadoEmDescSequenciaDesc(
            UUID empresaId, Instant desde, Pageable pagina);

    @EntityGraph(attributePaths = {"categoria", "meioPagamento"})
    Slice<LancamentoEntity> findByEmpresaIdAndCriadoPorAndCriadoEmGreaterThanEqualOrderByCriadoEmDescSequenciaDesc(
            UUID empresaId, String criadoPor, Instant desde, Pageable pagina);
}
