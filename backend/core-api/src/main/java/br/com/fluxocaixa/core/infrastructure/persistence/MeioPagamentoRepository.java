package br.com.fluxocaixa.core.infrastructure.persistence;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.repository.Repository;

public interface MeioPagamentoRepository extends Repository<MeioPagamentoEntity, UUID> {

    Optional<MeioPagamentoEntity> findById(UUID id);

    List<MeioPagamentoEntity> findAllByOrderByCodigo();
}
