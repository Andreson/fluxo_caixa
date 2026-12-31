package br.com.fluxocaixa.reports.api;

import java.time.Instant;
import java.util.Date;
import java.util.UUID;
import org.bson.Document;
import org.bson.types.Decimal128;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;

/** Grava extrato e totais no formato do consumer-consolidation-data. */
record Lancamentos(MongoTemplate mongo, UUID empresa) {

    static final UUID VENDAS = UUID.fromString("c1000000-0000-4000-8000-000000000001");
    static final UUID COMPRAS = UUID.fromString("c1000000-0000-4000-8000-000000000002");

    String gravar(String data, String registro, String tipo, UUID categoria, String meio, String valor, String texto) {
        String id = UUID.randomUUID().toString();
        String nome = categoria.equals(VENDAS) ? "Vendas" : "Compras";
        mongo.insert(new Document("_id", id).append("empresaId", empresa.toString()).append("sequencia", 1L)
                .append("categoria", new Document("id", categoria.toString()).append("nome", nome))
                .append("meioPagamento", new Document("codigo", meio).append("descricao", meio))
                .append("tipo", tipo).append("status", "LIQUIDADO").append("descricao", texto)
                .append("valor", Decimal128.parse(valor)).append("dataLancamento", data)
                .append("dataRegistro", registro).append("retroativo", data.compareTo(registro) < 0)
                .append("criadoEm", Date.from(Instant.parse(registro + "T12:00:00Z")))
                .append("criadoPor", "operador.a"), "extrato_lancamentos");
        mongo.upsert(Query.query(Criteria.where("_id").is(
                        String.join("#", empresa.toString(), data, tipo, categoria.toString(), meio))),
                new Update().setOnInsert("empresaId", empresa.toString()).setOnInsert("dataReferencia", data)
                        .setOnInsert("tipo", tipo).setOnInsert("categoriaId", categoria.toString())
                        .setOnInsert("categoriaNome", nome).setOnInsert("meioPagamento", meio)
                        .inc("total", Decimal128.parse(valor)).inc("quantidade", 1L), "totais_diarios");
        return id;
    }

    void saldo(String data, String abertura, String entradas, String saidas, String fechamento) {
        mongo.insert(new Document("_id", empresa + "#" + data).append("empresaId", empresa.toString())
                .append("dataReferencia", data).append("saldoAbertura", Decimal128.parse(abertura))
                .append("totalEntradas", Decimal128.parse(entradas)).append("totalSaidas", Decimal128.parse(saidas))
                .append("saldoFechamento", Decimal128.parse(fechamento)).append("quantidadeLancamentos", 1L),
                "saldo_diario_consolidado");
    }
}
