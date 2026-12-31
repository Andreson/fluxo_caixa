package br.com.fluxocaixa.core.infrastructure.persistence.repositories;

import br.com.fluxocaixa.core.infrastructure.persistence.entities.CategoriaEntity;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;

public interface CategoriaRepository extends Repository<CategoriaEntity, UUID> {

    Optional<CategoriaEntity> findByIdAndEmpresaId(UUID id, UUID empresaId);

    /** @return 0 se a empresa já tem uma categoria com esse nome */
    @Modifying
    @Query(nativeQuery = true, value = """
            INSERT INTO categoria (id, empresa_id, nome) VALUES (:id, :empresaId, :nome) ON CONFLICT DO NOTHING""")
    int inserirSeNomeLivre(UUID id, UUID empresaId, String nome);

    /** @return 0 se já estava inativa ou não existe na empresa */
    @Modifying
    @Query("UPDATE CategoriaEntity c SET c.ativo = false WHERE c.id = :id AND c.empresaId = :empresaId AND c.ativo")
    int inativar(UUID id, UUID empresaId);

    List<CategoriaEntity> findByEmpresaIdOrderByNome(UUID empresaId);

    List<CategoriaEntity> findByEmpresaIdAndAtivoOrderByNome(UUID empresaId, boolean ativo);
}
