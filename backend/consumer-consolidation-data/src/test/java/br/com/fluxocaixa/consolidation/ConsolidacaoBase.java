package br.com.fluxocaixa.consolidation;

import static org.springframework.data.mongodb.core.query.Criteria.where;
import static org.springframework.data.mongodb.core.query.Query.query;

import br.com.fluxocaixa.events.TransactionEvent;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.bson.Document;
import org.bson.types.Decimal128;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.domain.Sort;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/** MongoDB e RabbitMQ reais. Cada teste usa uma empresa nova, o que dispensa limpeza. */
@SpringBootTest
abstract class ConsolidacaoBase {

    static final LocalDate DIA = LocalDate.of(2026, 12, 10);
    static final UUID VENDAS = UUID.fromString("c1000000-0000-4000-8000-000000000001");

    @Autowired
    MongoTemplate mongo;

    @DynamicPropertySource
    static void propriedades(DynamicPropertyRegistry p) {
        p.add("CONSOLIDATION_MONGO_URI", () -> MongoDeTeste.uri("consolidation"));
        p.add("RABBITMQ_HOST", RabbitDeTeste.CONTAINER::getHost);
        p.add("spring.rabbitmq.port", RabbitDeTeste::porta);
        p.add("CONSOLIDATION_RABBITMQ_PASSWORD", () -> "teste");
    }

    static TransactionEvent lancamento(UUID empresa, long sequencia, String tipo, String valor, LocalDate dia) {
        return evento(empresa, sequencia, tipo, valor, dia, UUID.randomUUID(), null);
    }

    static TransactionEvent estorno(TransactionEvent original, long sequencia, LocalDate dia) {
        return evento(original.empresaId(), sequencia, "ENTRADA".equals(original.tipo()) ? "SAIDA" : "ENTRADA",
                original.valor(), dia, UUID.randomUUID(), original.lancamentoId());
    }

    private static TransactionEvent evento(
            UUID empresa, long sequencia, String tipo, String valor, LocalDate dia, UUID id, UUID estornoDe) {
        return new TransactionEvent(UUID.randomUUID(),
                estornoDe == null ? TransactionEvent.RECORDED : TransactionEvent.REVERSED,
                TransactionEvent.SCHEMA_VERSION, "correlacao", empresa, "America/Sao_Paulo", sequencia, id, estornoDe,
                new TransactionEvent.Categoria(VENDAS, "Vendas"), new TransactionEvent.MeioPagamento("PIX", "Pix"),
                tipo, "LIQUIDADO", "Teste", valor, dia,
                Instant.parse("2026-12-15T15:00:00Z"), "operador.a");
    }

    List<Document> saldos(UUID empresa) {
        return mongo.find(query(where("empresaId").is(empresa.toString())).with(Sort.by("dataReferencia")),
                Document.class, "saldo_diario_consolidado");
    }

    Document extrato(UUID lancamento) {
        return mongo.findById(lancamento.toString(), Document.class, "extrato_lancamentos");
    }

    Document controle(UUID empresa) {
        return mongo.findById(empresa.toString(), Document.class, "controle_consolidacao");
    }

    static BigDecimal decimal(Document d, String campo) {
        return d.get(campo, Decimal128.class).bigDecimalValue();
    }
}
