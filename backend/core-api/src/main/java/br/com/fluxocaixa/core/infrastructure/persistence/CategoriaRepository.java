package br.com.fluxocaixa.core.infrastructure.persistence;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.repository.Repository;

public interface CategoriaRepository extends Repository<CategoriaEntity, UUID> {

    Optional<CategoriaEntity> findByIdAndEmpresaId(UUID id, UUID empresaId);

    List<CategoriaEntity> findByEmpresaIdOrderByNome(UUID empresaId);

    List<CategoriaEntity> findByEmpresaIdAndAtivoOrderByNome(UUID empresaId, boolean ativo);
}
