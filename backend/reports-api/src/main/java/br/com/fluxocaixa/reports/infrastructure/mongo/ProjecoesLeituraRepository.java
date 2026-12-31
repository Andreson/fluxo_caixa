package br.com.fluxocaixa.reports.infrastructure.mongo;

import static org.springframework.data.mongodb.core.query.Criteria.where;
import static org.springframework.data.mongodb.core.query.Query.query;

import br.com.fluxocaixa.reports.application.RelatorioSaldo.LancamentoTardio;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;
import org.bson.Document;
import org.bson.types.Decimal128;
import org.springframework.data.domain.Sort;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.stereotype.Repository;

/** Leitura das projeções gravadas pelo consumer-consolidation-data. Datas são texto ISO. */
@Repository
public class ProjecoesLeituraRepository {

    private static final String SALDO = "saldo_diario_consolidado";
    private static final String FUSO_PADRAO = "America/Sao_Paulo";

    public record Controle(Instant atualizadoAte, String fuso) {}

    public record Saldo(
            BigDecimal abertura, BigDecimal entradas, BigDecimal saidas, BigDecimal fechamento, long quantidade) {}

    private final MongoTemplate mongo;

    ProjecoesLeituraRepository(MongoTemplate mongo) {
        this.mongo = mongo;
    }

    public Controle controle(UUID empresaId) {
        Document d = mongo.findOne(
                query(where("_id").is(empresaId.toString())), Document.class, "controle_consolidacao");
        if (d == null) {
            return new Controle(null, FUSO_PADRAO);
        }
        return new Controle(
                d.getDate("atualizadoAte") == null ? null : d.getDate("atualizadoAte").toInstant(),
                d.get("fusoHorario", FUSO_PADRAO));
    }

    public Map<LocalDate, Saldo> saldos(UUID empresaId, LocalDate inicio, LocalDate fim) {
        return mongo.find(query(where("empresaId").is(empresaId.toString())
                        .and("dataReferencia").gte(inicio.toString()).lte(fim.toString())), Document.class, SALDO)
                .stream().collect(Collectors.toMap(
                        d -> LocalDate.parse(d.getString("dataReferencia")),
                        d -> new Saldo(decimal(d, "saldoAbertura"), decimal(d, "totalEntradas"),
                                decimal(d, "totalSaidas"), decimal(d, "saldoFechamento"),
                                d.get("quantidadeLancamentos", Number.class).longValue())));
    }

    /** Fechamento do último dia com movimento antes da data, ou zero. */
    public BigDecimal fechamentoAnterior(UUID empresaId, LocalDate data) {
        Document d = mongo.findOne(
                query(where("empresaId").is(empresaId.toString()).and("dataReferencia").lt(data.toString()))
                        .with(Sort.by(Sort.Direction.DESC, "dataReferencia")).limit(1), Document.class, SALDO);
        return d == null ? BigDecimal.ZERO : decimal(d, "saldoFechamento");
    }

    /** Lançamentos retroativos que alteraram algum dia encerrado do período. */
    public List<LancamentoTardio> tardios(UUID empresaId, LocalDate inicio, LocalDate fim) {
        return mongo.find(query(where("empresaId").is(empresaId.toString()).and("retroativo").is(true)
                                .and("dataLancamento").lte(fim.toString()).and("dataRegistro").gt(inicio.toString()))
                        .with(Sort.by("dataLancamento", "sequencia")), Document.class, "extrato_lancamentos")
                .stream().map(d -> new LancamentoTardio(
                        UUID.fromString(d.getString("_id")), d.getString("tipo"), decimal(d, "valor"),
                        LocalDate.parse(d.getString("dataLancamento")), LocalDate.parse(d.getString("dataRegistro")),
                        d.getDate("criadoEm").toInstant()))
                .toList();
    }

    private static BigDecimal decimal(Document d, String campo) {
        return d.get(campo, Decimal128.class).bigDecimalValue();
    }
}
