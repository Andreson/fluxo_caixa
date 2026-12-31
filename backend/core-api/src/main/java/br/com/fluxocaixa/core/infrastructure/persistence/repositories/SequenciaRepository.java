package br.com.fluxocaixa.core.infrastructure.persistence.repositories;

import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/** Sequência contígua por empresa (D1). O bloqueio da linha dura até o fim da transação. */
@Repository
@Transactional(propagation = Propagation.MANDATORY)
public class SequenciaRepository {

    private final JdbcClient jdbc;

    public SequenciaRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /** Serializa os registros da empresa sem consumir número. */
    public void bloquear(UUID empresaId) {
        jdbc.sql("SELECT ultima_sequencia FROM empresa_sequencia WHERE empresa_id = ? FOR UPDATE")
                .param(empresaId).query(Long.class).single();
    }

    public long proxima(UUID empresaId) {
        return jdbc.sql("""
                        UPDATE empresa_sequencia SET ultima_sequencia = ultima_sequencia + 1
                        WHERE empresa_id = ? RETURNING ultima_sequencia""")
                .param(empresaId).query(Long.class).single();
    }
}
