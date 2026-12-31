package br.com.fluxocaixa.reports.infrastructure.audit;

import java.time.Clock;
import java.util.Date;
import java.util.UUID;
import org.bson.Document;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessException;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.stereotype.Component;

/** Trilha de exportações e de acessos negados. */
@Component
public class AuditoriaLeituraWriter {

    private static final Logger LOG = LoggerFactory.getLogger(AuditoriaLeituraWriter.class);

    private final MongoTemplate mongo;
    private final Clock relogio;

    AuditoriaLeituraWriter(MongoTemplate mongo, Clock relogio) {
        this.mongo = mongo;
        this.relogio = relogio;
    }

    public void acessoNegado(UUID empresaId, String usuario) {
        try {
            registrar(empresaId, usuario, "ACESSO_NEGADO");
        } catch (DataAccessException e) {
            // O acesso continua negado mesmo sem o registro; o log preserva o rastro.
            LOG.error("Acesso negado sem registro na auditoria: empresa {}, usuário {}", empresaId, usuario);
        }
    }

    /** Propaga a falha: exportar sem deixar registro não é permitido (FR-026). */
    public void registrar(UUID empresaId, String usuario, String acao) {
        mongo.insert(new Document("_id", UUID.randomUUID().toString())
                .append("empresaId", empresaId.toString())
                .append("usuario", usuario)
                .append("acao", acao)
                .append("ocorridoEm", Date.from(relogio.instant())), "auditoria_leitura");
    }
}
