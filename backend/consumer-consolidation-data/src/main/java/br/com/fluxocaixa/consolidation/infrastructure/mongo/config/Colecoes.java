package br.com.fluxocaixa.consolidation.infrastructure.mongo.config;

import com.mongodb.MongoCommandException;
import com.mongodb.client.MongoDatabase;
import com.mongodb.client.model.IndexOptions;
import com.mongodb.client.model.Indexes;
import java.util.List;
import java.util.concurrent.TimeUnit;
import org.springframework.beans.factory.InitializingBean;
import org.springframework.data.mongodb.MongoDatabaseFactory;
import org.springframework.stereotype.Component;

/** Cria coleções e índices antes do consumo; repetir não tem efeito. */
@Component
public class Colecoes implements InitializingBean {

    public static final String CONTROLE = "controle_consolidacao";
    public static final String SALDO = "saldo_diario_consolidado";
    public static final String TOTAIS = "totais_diarios";
    public static final String EXTRATO = "extrato_lancamentos";
    public static final String EVENTOS = "eventos_processados";
    private static final int JA_EXISTE = 48;

    private final MongoDatabaseFactory fabrica;

    Colecoes(MongoDatabaseFactory fabrica) {
        this.fabrica = fabrica;
    }

    @Override
    public void afterPropertiesSet() {
        MongoDatabase banco = fabrica.getMongoDatabase();
        for (String colecao : List.of(CONTROLE, SALDO, TOTAIS, EXTRATO, EVENTOS)) {
            try {
                banco.createCollection(colecao);
            } catch (MongoCommandException e) {
                if (e.getErrorCode() != JA_EXISTE) {
                    throw e;
                }
            }
        }
        banco.getCollection(SALDO).createIndex(
                Indexes.ascending("empresaId", "dataReferencia"), new IndexOptions().unique(true));
        banco.getCollection(TOTAIS).createIndex(Indexes.ascending("empresaId", "dataReferencia"));
        banco.getCollection(EXTRATO).createIndex(Indexes.ascending("empresaId", "dataLancamento", "sequencia"));
        banco.getCollection(EXTRATO).createIndex(Indexes.ascending("empresaId", "retroativo", "dataLancamento"));
        banco.getCollection(EXTRATO).createIndex(Indexes.ascending("estornoDeId"));
        banco.getCollection(EVENTOS).createIndex(
                Indexes.ascending("processadoEm"), new IndexOptions().expireAfter(90L, TimeUnit.DAYS));
    }
}
