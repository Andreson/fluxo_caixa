package br.com.fluxocaixa.core.infrastructure.persistence.repositories;

import br.com.fluxocaixa.core.infrastructure.persistence.entities.MeioPagamentoEntity;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.repository.Repository;

public interface MeioPagamentoRepository extends Repository<MeioPagamentoEntity, UUID> {

    Optional<MeioPagamentoEntity> findById(UUID id);

    List<MeioPagamentoEntity> findAllByOrderByCodigo();
}
