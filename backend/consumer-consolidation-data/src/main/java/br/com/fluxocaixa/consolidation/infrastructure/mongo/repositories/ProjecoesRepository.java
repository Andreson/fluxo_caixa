package br.com.fluxocaixa.consolidation.infrastructure.mongo.repositories;

import static org.springframework.data.mongodb.core.query.Criteria.where;
import static org.springframework.data.mongodb.core.query.Query.query;

import br.com.fluxocaixa.consolidation.domain.model.ControleConsolidacao;
import br.com.fluxocaixa.consolidation.domain.model.SaldoDiario;
import br.com.fluxocaixa.consolidation.infrastructure.mongo.config.Colecoes;
import br.com.fluxocaixa.events.TransactionEvent;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Date;
import java.util.TreeSet;
import java.util.UUID;
import org.bson.Document;
import org.bson.types.Decimal128;
import org.springframework.data.domain.Sort;
import org.springframework.data.mongodb.core.FindAndModifyOptions;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;
import org.springframework.stereotype.Repository;

/**
 * Projeções de leitura. Datas são texto ISO (yyyy-MM-dd), que ordena corretamente e não depende de fuso;
 * identificadores também são texto. Chamar somente dentro de {@link br.com.fluxocaixa.consolidation.infrastructure.mongo.config.TransacaoMongo}.
 */
@Repository
public class ProjecoesRepository {

    private final MongoTemplate mongo;

    ProjecoesRepository(MongoTemplate mongo) {
        this.mongo = mongo;
    }

    /** Escreve no controle antes de tudo, para que eventos da mesma empresa conflitem (D2). */
    public ControleConsolidacao bloquearControle(UUID empresaId) {
        Document d = mongo.findAndModify(porId(empresaId.toString()), new Update().inc("versao", 1),
                FindAndModifyOptions.options().upsert(true).returnNew(true), Document.class, Colecoes.CONTROLE);
        if (d == null || !d.containsKey("sequenciaContigua")) {
            return ControleConsolidacao.inicial();
        }
        Document h = d.get("ultimoHeartbeat", Document.class);
        return new ControleConsolidacao(
                d.getLong("sequenciaContigua"), new TreeSet<>(d.getList("sequenciasAdiantadas", Long.class)),
                h == null ? null : new ControleConsolidacao.Heartbeat(h.getLong("sequencia"), instante(h, "capturadoEm")),
                instante(d, "atualizadoAte"));
    }

    /** @param fuso nulo mantém o já gravado; heartbeats não o informam */
    public void gravarControle(UUID empresaId, ControleConsolidacao c, String fuso) {
        Update u = new Update()
                .set("sequenciaContigua", c.contigua())
                .set("sequenciasAdiantadas", new ArrayList<>(c.adiantadas()))
                .set("atualizadoAte", data(c.atualizadoAte()));
        if (c.heartbeat() != null) {
            u.set("ultimoHeartbeat", new Document("sequencia", c.heartbeat().sequencia())
                    .append("capturadoEm", data(c.heartbeat().capturadoEm())));
        }
        if (fuso != null) {
            u.set("fusoHorario", fuso);
        }
        mongo.updateFirst(porId(empresaId.toString()), u, Colecoes.CONTROLE);
    }

    public void gravarRazaoSocial(UUID empresaId, String razaoSocial) {
        mongo.updateFirst(porId(empresaId.toString()), Update.update("razaoSocial", razaoSocial), Colecoes.CONTROLE);
    }

    public boolean jaProcessado(UUID eventoId) {
        return mongo.exists(porId(eventoId.toString()), Colecoes.EVENTOS);
    }

    public void marcarProcessado(TransactionEvent e, Instant agora) {
        mongo.insert(new Document("_id", e.eventId().toString()).append("tipoEvento", e.eventType())
                .append("processadoEm", data(agora)), Colecoes.EVENTOS);
    }

    /** O original fica marcado como estornado em qualquer ordem de chegada. */
    public void gravarExtrato(TransactionEvent e, BigDecimal valor, LocalDate dataRegistro) {
        boolean estornoJaChegou = mongo.exists(
                query(where("estornoDeId").is(e.lancamentoId().toString())), Colecoes.EXTRATO);
        mongo.insert(new Document("_id", e.lancamentoId().toString())
                .append("empresaId", e.empresaId().toString())
                .append("sequencia", e.sequencia())
                .append("categoria", new Document("id", e.categoria().id().toString())
                        .append("nome", e.categoria().nome()))
                .append("meioPagamento", new Document("codigo", e.meioPagamento().codigo())
                        .append("descricao", e.meioPagamento().descricao()))
                .append("tipo", e.tipo())
                .append("status", estornoJaChegou ? "ESTORNADO" : e.status())
                .append("descricao", e.descricao())
                .append("valor", new Decimal128(valor))
                .append("dataLancamento", e.dataLancamento().toString())
                .append("dataRegistro", dataRegistro.toString())
                .append("retroativo", e.dataLancamento().isBefore(dataRegistro))
                .append("estornoDeId", e.estornoDeId() == null ? null : e.estornoDeId().toString())
                .append("criadoEm", data(e.criadoEm()))
                .append("criadoPor", e.criadoPor()), Colecoes.EXTRATO);
        if (e.estornoDeId() != null) {
            mongo.updateFirst(porId(e.estornoDeId().toString()), Update.update("status", "ESTORNADO"), Colecoes.EXTRATO);
        }
    }

    public void somarTotais(TransactionEvent e, BigDecimal valor) {
        String dia = e.dataLancamento().toString();
        String id = String.join("#", e.empresaId().toString(), dia, e.tipo(),
                e.categoria().id().toString(), e.meioPagamento().codigo());
        mongo.upsert(porId(id), new Update()
                .setOnInsert("empresaId", e.empresaId().toString())
                .setOnInsert("dataReferencia", dia)
                .setOnInsert("tipo", e.tipo())
                .setOnInsert("categoriaId", e.categoria().id().toString())
                .setOnInsert("categoriaNome", e.categoria().nome())
                .setOnInsert("meioPagamento", e.meioPagamento().codigo())
                .inc("total", new Decimal128(valor))
                .inc("quantidade", 1L), Colecoes.TOTAIS);
    }

    /** Saldo do dia ou, se for o primeiro movimento dele, um dia aberto com o fechamento anterior. */
    public SaldoDiario saldoDoDia(UUID empresaId, LocalDate dia) {
        Document d = mongo.findOne(porId(idSaldo(empresaId, dia)), Document.class, Colecoes.SALDO);
        if (d != null) {
            return new SaldoDiario(decimal(d, "saldoAbertura"), decimal(d, "totalEntradas"),
                    decimal(d, "totalSaidas"), d.getLong("quantidadeLancamentos"));
        }
        Document anterior = mongo.findOne(
                query(where("empresaId").is(empresaId.toString()).and("dataReferencia").lt(dia.toString()))
                        .with(Sort.by(Sort.Direction.DESC, "dataReferencia")).limit(1),
                Document.class, Colecoes.SALDO);
        return SaldoDiario.abrir(anterior == null ? BigDecimal.ZERO : decimal(anterior, "saldoFechamento"));
    }

    public void gravarSaldo(UUID empresaId, LocalDate dia, SaldoDiario s) {
        mongo.save(new Document("_id", idSaldo(empresaId, dia))
                .append("empresaId", empresaId.toString())
                .append("dataReferencia", dia.toString())
                .append("saldoAbertura", new Decimal128(s.abertura()))
                .append("totalEntradas", new Decimal128(s.entradas()))
                .append("totalSaidas", new Decimal128(s.saidas()))
                .append("saldoFechamento", new Decimal128(s.fechamento()))
                .append("quantidadeLancamentos", s.quantidade()), Colecoes.SALDO);
    }

    public void deslocarDiasPosteriores(UUID empresaId, LocalDate dia, BigDecimal efeito) {
        mongo.updateMulti(
                query(where("empresaId").is(empresaId.toString()).and("dataReferencia").gt(dia.toString())),
                new Update().inc("saldoAbertura", new Decimal128(efeito)).inc("saldoFechamento", new Decimal128(efeito)),
                Colecoes.SALDO);
    }

    private static String idSaldo(UUID empresaId, LocalDate dia) {
        return empresaId + "#" + dia;
    }

    private static Query porId(String id) {
        return query(where("_id").is(id));
    }

    private static BigDecimal decimal(Document d, String campo) {
        return d.get(campo, Decimal128.class).bigDecimalValue();
    }

    private static Instant instante(Document d, String campo) {
        Date valor = d.getDate(campo);
        return valor == null ? null : valor.toInstant();
    }

    private static Date data(Instant instante) {
        return instante == null ? null : Date.from(instante);
    }
}
