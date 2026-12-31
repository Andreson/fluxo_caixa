package br.com.fluxocaixa.events;

import static org.assertj.core.api.Assertions.assertThat;

import com.networknt.schema.InputFormat;
import com.networknt.schema.Schema;
import com.networknt.schema.SchemaRegistry;
import com.networknt.schema.SpecificationVersion;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

class EventSchemaTest {

    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static Schema schema;

    @BeforeAll
    static void carregarContrato() throws IOException {
        Path contrato = Path.of(System.getProperty("raiz.projeto"),
                "specs/001-fluxo-caixa-diario/contracts/events.schema.json");
        schema = SchemaRegistry.withDefaultDialect(SpecificationVersion.DRAFT_2020_12)
                .getSchema(Files.readString(contrato), InputFormat.JSON);
    }

    @Test
    void lancamentoSegueOContrato() {
        String json = JSON.writeValueAsString(evento(TransactionEvent.RECORDED, null, "100.00"));

        assertThat(schema.validate(json, InputFormat.JSON)).isEmpty();
        assertThat(JSON.readValue(json, TransactionEvent.class))
                .isEqualTo(JSON.readValue(JSON.writeValueAsString(JSON.readValue(json, TransactionEvent.class)),
                        TransactionEvent.class));
        assertThat(json).contains("\"dataLancamento\":\"2026-12-30\"", "\"criadoEm\":\"2026-12-30T12:00:00Z\"");
    }

    @Test
    void estornoSegueOContrato() {
        String json = JSON.writeValueAsString(evento(TransactionEvent.REVERSED, UUID.randomUUID(), "0.01"));

        assertThat(schema.validate(json, InputFormat.JSON)).isEmpty();
    }

    @Test
    void heartbeatSegueOContrato() {
        String json = JSON.writeValueAsString(
                ConsolidationHeartbeat.de(UUID.randomUUID(), 0, Instant.parse("2026-12-30T12:00:00Z"), "Padaria São João"));

        assertThat(schema.validate(json, InputFormat.JSON)).isEmpty();
    }

    @Test
    void contratoRecusaValorSemDuasCasas() {
        String json = JSON.writeValueAsString(evento(TransactionEvent.RECORDED, null, "100"));

        assertThat(schema.validate(json, InputFormat.JSON)).isNotEmpty();
    }

    private static TransactionEvent evento(String tipo, UUID estornoDe, String valor) {
        return new TransactionEvent(
                UUID.randomUUID(), tipo, TransactionEvent.SCHEMA_VERSION, "correlacao", UUID.randomUUID(),
                "America/Sao_Paulo", 1, UUID.randomUUID(), estornoDe,
                new TransactionEvent.Categoria(UUID.randomUUID(), "Vendas"),
                new TransactionEvent.MeioPagamento("PIX", "PIX"), "ENTRADA", "LIQUIDADO", null, valor,
                LocalDate.of(2026, 12, 30), Instant.parse("2026-12-30T12:00:00Z"), "operador.a");
    }
}
