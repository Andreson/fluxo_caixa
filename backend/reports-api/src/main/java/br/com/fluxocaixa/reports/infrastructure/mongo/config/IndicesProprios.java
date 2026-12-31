package br.com.fluxocaixa.reports.infrastructure.mongo.config;

import br.com.fluxocaixa.reports.infrastructure.mongo.repositories.JobExportacaoRepository;
import com.mongodb.client.model.Indexes;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.dao.DataAccessException;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.stereotype.Component;

/** Índices das coleções que pertencem à reports-api; os das projeções são do consumidor. */
@Component
class IndicesProprios {

    private static final Logger LOG = LoggerFactory.getLogger(IndicesProprios.class);

    private final MongoTemplate mongo;

    IndicesProprios(MongoTemplate mongo) {
        this.mongo = mongo;
    }

    @EventListener(ApplicationReadyEvent.class)
    void criar() {
        try {
            criar(JobExportacaoRepository.COLECAO, "status", "posseAte");
            criar("auditoria_leitura", "empresaId", "ocorridoEm");
        } catch (DataAccessException e) {
            // A API sobe mesmo assim: sem o índice, as consultas só ficam mais lentas.
            LOG.error("Índices não criados: {}", e.getClass().getSimpleName());
        }
    }

    private void criar(String colecao, String... campos) {
        mongo.execute(colecao, c -> c.createIndex(Indexes.ascending(campos)));
    }
}
