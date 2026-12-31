package br.com.fluxocaixa.reports.infrastructure.mongo.repositories;

import static org.springframework.data.mongodb.core.query.Criteria.where;
import static org.springframework.data.mongodb.core.query.Query.query;

import br.com.fluxocaixa.reports.application.dto.RelatorioSaldo.LancamentoTardio;
import br.com.fluxocaixa.reports.domain.model.Filtro;
import br.com.fluxocaixa.reports.domain.model.LinhaExtrato;
import br.com.fluxocaixa.reports.domain.model.Periodo;
import br.com.fluxocaixa.reports.infrastructure.mongo.entities.Controle;
import br.com.fluxocaixa.reports.infrastructure.mongo.entities.Saldo;
import br.com.fluxocaixa.reports.infrastructure.mongo.entities.Total;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.bson.Document;
import org.bson.types.Decimal128;
import org.springframework.data.domain.Sort;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.aggregation.Aggregation;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.stereotype.Repository;

/** Leitura das projeções gravadas pelo consumer-consolidation-data. Datas são texto ISO. */
@Repository
public class ProjecoesLeituraRepository {

    private static final String SALDO = "saldo_diario_consolidado";
    private static final String EXTRATO = "extrato_lancamentos";
    private static final String FUSO_PADRAO = "America/Sao_Paulo";

    private final MongoTemplate mongo;

    ProjecoesLeituraRepository(MongoTemplate mongo) {
        this.mongo = mongo;
    }

    public Controle controle(UUID empresaId) {
        Document d = mongo.findOne(
                query(where("_id").is(empresaId.toString())), Document.class, "controle_consolidacao");
        if (d == null) {
            return new Controle(null, FUSO_PADRAO, null);
        }
        return new Controle(
                d.getDate("atualizadoAte") == null ? null : d.getDate("atualizadoAte").toInstant(),
                d.get("fusoHorario", FUSO_PADRAO), d.getString("razaoSocial"));
    }

    public Map<LocalDate, Saldo> saldos(UUID empresaId, Periodo periodo) {
        return mongo.find(query(noPeriodo(empresaId, "dataReferencia", periodo)), Document.class, SALDO)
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
    public List<LancamentoTardio> tardios(UUID empresaId, Periodo periodo, Filtro filtro) {
        return mongo.find(query(filtrarExtrato(where("empresaId").is(empresaId.toString()).and("retroativo").is(true)
                                .and("dataLancamento").lte(periodo.fim().toString())
                                .and("dataRegistro").gt(periodo.inicio().toString()), filtro))
                        .with(Sort.by("dataLancamento", "sequencia")), Document.class, EXTRATO)
                .stream().map(d -> new LancamentoTardio(
                        UUID.fromString(d.getString("_id")), d.getString("tipo"), decimal(d, "valor"),
                        LocalDate.parse(d.getString("dataLancamento")), LocalDate.parse(d.getString("dataRegistro")),
                        d.getDate("criadoEm").toInstant()))
                .toList();
    }

    /** Soma por dia e tipo, sem ler lançamentos individuais (D3). */
    public List<Total> totaisPorDia(UUID empresaId, Periodo periodo, Filtro filtro) {
        return totais(empresaId, periodo, filtro, "dataReferencia");
    }

    public List<Total> totaisPorCategoria(UUID empresaId, Periodo periodo, Filtro filtro) {
        return totais(empresaId, periodo, filtro, "categoriaId");
    }

    private List<Total> totais(UUID empresaId, Periodo periodo, Filtro filtro, String dimensao) {
        Criteria c = noPeriodo(empresaId, "dataReferencia", periodo);
        if (filtro.tipo() != null) {
            c.and("tipo").is(filtro.tipo());
        }
        if (filtro.categoriaId() != null) {
            c.and("categoriaId").is(filtro.categoriaId().toString());
        }
        if (filtro.meioPagamento() != null) {
            c.and("meioPagamento").is(filtro.meioPagamento());
        }
        return mongo.aggregate(Aggregation.newAggregation(
                        Aggregation.match(c),
                        Aggregation.group(dimensao, "tipo").first("categoriaNome").as("nome")
                                .sum("total").as("total").sum("quantidade").as("quantidade")),
                        "totais_diarios", Document.class).getMappedResults().stream()
                .map(d -> {
                    Document chave = d.get("_id", Document.class);
                    return new Total(chave.getString(dimensao), d.getString("nome"),
                            "ENTRADA".equals(chave.getString("tipo")), decimal(d, "total"),
                            d.get("quantidade", Number.class).longValue());
                })
                .toList();
    }

    /** Nome da categoria no período ou, se não houver movimento nele, em qualquer outro dia. */
    public Optional<String> nomeDaCategoria(UUID empresaId, Periodo periodo, UUID categoriaId) {
        String id = categoriaId.toString();
        return Optional.ofNullable(mongo.findOne(
                        query(noPeriodo(empresaId, "dataReferencia", periodo).and("categoriaId").is(id)),
                        Document.class, "totais_diarios"))
                .or(() -> Optional.ofNullable(mongo.findOne(
                        query(where("empresaId").is(empresaId.toString()).and("categoriaId").is(id)),
                        Document.class, "totais_diarios")))
                .map(d -> d.getString("categoriaNome"));
    }

    public Optional<String> descricaoDoMeio(UUID empresaId, Periodo periodo, String codigo) {
        return Optional.ofNullable(mongo.findOne(
                        query(noPeriodo(empresaId, "dataLancamento", periodo).and("meioPagamento.codigo").is(codigo)),
                        Document.class, EXTRATO))
                .map(d -> d.get("meioPagamento", Document.class).getString("descricao"));
    }

    /** Lê o extrato por cursor: o período pode ter mais lançamentos do que cabe na memória. */
    public void percorrerExtrato(UUID empresaId, Periodo periodo, Filtro filtro, String fuso, Consumer<LinhaExtrato> uso) {
        ZoneId zona = ZoneId.of(fuso);
        try (Stream<Document> documentos = mongo.stream(
                query(filtrarExtrato(noPeriodo(empresaId, "dataLancamento", periodo), filtro))
                        .with(Sort.by("dataLancamento", "sequencia")), Document.class, EXTRATO)) {
            documentos.map(d -> new LinhaExtrato(d.getString("_id"), LocalDate.parse(d.getString("dataLancamento")),
                    d.getString("tipo"), d.get("categoria", Document.class).getString("nome"),
                    d.get("meioPagamento", Document.class).getString("descricao"), d.getString("descricao"),
                    decimal(d, "valor"), d.getString("status"),
                    LocalDateTime.ofInstant(d.getDate("criadoEm").toInstant(), zona).truncatedTo(ChronoUnit.SECONDS),
                    d.getString("criadoPor"), d.getString("estornoDeId"))).forEach(uso);
        }
    }

    private static Criteria noPeriodo(UUID empresaId, String campo, Periodo p) {
        return where("empresaId").is(empresaId.toString())
                .and(campo).gte(p.inicio().toString()).lte(p.fim().toString());
    }

    private static Criteria filtrarExtrato(Criteria c, Filtro filtro) {
        if (filtro.tipo() != null) {
            c.and("tipo").is(filtro.tipo());
        }
        if (filtro.categoriaId() != null) {
            c.and("categoria.id").is(filtro.categoriaId().toString());
        }
        if (filtro.meioPagamento() != null) {
            c.and("meioPagamento.codigo").is(filtro.meioPagamento());
        }
        return c;
    }

    private static BigDecimal decimal(Document d, String campo) {
        return d.get(campo, Decimal128.class).bigDecimalValue();
    }
}
