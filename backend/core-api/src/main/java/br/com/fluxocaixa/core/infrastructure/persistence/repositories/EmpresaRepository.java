package br.com.fluxocaixa.core.infrastructure.persistence.repositories;

import br.com.fluxocaixa.core.infrastructure.persistence.entities.EmpresaEntity;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.repository.Repository;

public interface EmpresaRepository extends Repository<EmpresaEntity, UUID> {

    Optional<EmpresaEntity> findByIdAndAtivoTrue(UUID id);
}
