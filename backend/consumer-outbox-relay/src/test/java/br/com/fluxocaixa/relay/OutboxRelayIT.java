package br.com.fluxocaixa.relay;

import static org.assertj.core.api.Assertions.assertThat;

import br.com.fluxocaixa.relay.application.PublicarHeartbeat;
import br.com.fluxocaixa.relay.application.PublicarOutbox;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.MountableFile;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

@SpringBootTest(properties = "app.relay.agendamento=false")
class OutboxRelayIT {

    private static final UUID EMPRESA_A = UUID.fromString("11111111-1111-4111-8111-111111111111");
    private static final UUID EMPRESA_B = UUID.fromString("22222222-2222-4222-8222-222222222222");
    private static final String FILA = "consolidation.transactions.q";
    private static final Path RAIZ = Path.of(System.getProperty("raiz.projeto"));
    private static final RabbitTemplate ADMIN = RabbitDeTeste.admin();
    private static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer("postgres:17")
            .withEnv("CORE_MIGRACAO_PASSWORD", "teste")
            .withEnv("CORE_API_DB_PASSWORD", "teste")
            .withEnv("OUTBOX_RELAY_DB_PASSWORD", "teste")
            .withCopyFileToContainer(MountableFile.forHostPath(RAIZ.resolve("infra/postgres/init-usuarios.sh"), 0755),
                    "/docker-entrypoint-initdb.d/init-usuarios.sh");

    static {
        POSTGRES.start();
        // O esquema pertence à core-api; aqui só se executam os mesmos arquivos.
        Path db = RAIZ.resolve("backend/core-api/src/main/resources/db");
        JdbcTemplate dono = new JdbcTemplate(new DriverManagerDataSource(url(), "core_migracao", "teste"));
        for (String pasta : List.of("migration", "dev")) {
            try (Stream<Path> arquivos = Files.list(db.resolve(pasta))) {
                for (Path arquivo : arquivos.sorted().toList()) {
                    dono.execute(Files.readString(arquivo));
                }
            } catch (IOException e) {
                throw new ExceptionInInitializerError(e);
            }
        }
    }

    @Autowired
    private PublicarOutbox outbox;

    @Autowired
    private PublicarHeartbeat heartbeat;

    private final JdbcClient banco =
            JdbcClient.create(new DriverManagerDataSource(url(), "core_migracao", "teste"));

    @DynamicPropertySource
    static void propriedades(DynamicPropertyRegistry p) {
        p.add("OUTBOX_RELAY_DB_URL", OutboxRelayIT::url);
        p.add("OUTBOX_RELAY_DB_PASSWORD", () -> "teste");
        p.add("RABBITMQ_HOST", RabbitDeTeste.CONTAINER::getHost);
        p.add("spring.rabbitmq.port", RabbitDeTeste::porta);
        p.add("OUTBOX_RELAY_RABBITMQ_PASSWORD", () -> "teste");
    }

    private static String url() {
        return "jdbc:postgresql://%s:%d/fluxo_caixa".formatted(POSTGRES.getHost(), POSTGRES.getMappedPort(5432));
    }

    @BeforeEach
    void limpar() {
        banco.sql("UPDATE outbox_event SET status = 'PUBLISHED' WHERE status = 'PENDING'").update();
        ADMIN.execute(canal -> canal.queuePurge(FILA));
    }

    @Test
    void publicaERegistraOQueFoiConfirmado() {
        UUID id = pendente(EMPRESA_A, "TransactionReversed");

        outbox.executar();

        Message m = ADMIN.receive(FILA, 5_000);
        assertThat(m).isNotNull();
        assertThat(m.getMessageProperties().getMessageId()).isEqualTo(id.toString());
        assertThat(m.getMessageProperties().getReceivedRoutingKey()).isEqualTo("transaction.reversed");
        assertThat(m.getMessageProperties().<String>getHeader("correlation_id")).isEqualTo("correlacao-1");
        assertThat(m.getMessageProperties().<String>getHeader("traceparent")).startsWith("00-");
        assertThat(new String(m.getBody(), StandardCharsets.UTF_8)).contains("\"valor\"", "10.00");
        assertThat(status(id)).isEqualTo("PUBLISHED");

        outbox.executar();
        assertThat(ADMIN.receive(FILA, 500)).as("não publica de novo").isNull();
    }

    @Test
    void semRabbitMqOEventoContinuaPendenteEDepoisEPublicado() {
        UUID id = pendente(EMPRESA_A, "TransactionRecorded");
        RabbitDeTeste.pausar(RabbitDeTeste.CONTAINER);
        try {
            assertThat(outbox.executar()).isFalse();
        } finally {
            RabbitDeTeste.retomar(RabbitDeTeste.CONTAINER);
        }
        assertThat(status(id)).isEqualTo("PENDING");
        assertThat(banco.sql("SELECT retry_count FROM outbox_event WHERE id = ? AND next_attempt_at > created_at")
                .param(id).query(Integer.class).single()).isEqualTo(1);

        banco.sql("UPDATE outbox_event SET next_attempt_at = now() WHERE id = ?").param(id).update();
        outbox.executar();

        assertThat(status(id)).isEqualTo("PUBLISHED");
        assertThat(recebidas()).contains(id.toString());
    }

    @Test
    void duasInstanciasSimultaneasNaoRepetemEventos() {
        List<String> ids = new ArrayList<>();
        for (int i = 0; i < 250; i++) {
            ids.add(pendente(i % 2 == 0 ? EMPRESA_A : EMPRESA_B, "TransactionRecorded").toString());
        }
        Runnable instancia = () -> {
            while (outbox.executar()) {
                // Continua até acabar o acúmulo.
            }
        };

        CompletableFuture.allOf(CompletableFuture.runAsync(instancia), CompletableFuture.runAsync(instancia)).join();
        instancia.run();

        assertThat(recebidas()).containsExactlyInAnyOrderElementsOf(ids);
    }

    @Test
    void heartbeatInformaAUltimaSequenciaDeCadaEmpresaMesmoPendente() {
        pendente(EMPRESA_A, "TransactionRecorded");
        long ultima = banco.sql("SELECT max(sequencia) FROM outbox_event WHERE empresa_id = ?")
                .param(EMPRESA_A).query(Long.class).single();
        Instant antes = Instant.now().minusSeconds(5);

        heartbeat.executar();

        List<JsonNode> recebidos = new ArrayList<>();
        for (Message m; (m = ADMIN.receive(FILA, 2_000)) != null; ) {
            assertThat(m.getMessageProperties().getReceivedRoutingKey()).isEqualTo("consolidation.heartbeat");
            recebidos.add(JsonMapper.shared().readTree(m.getBody()));
        }
        assertThat(recebidos).extracting(h -> h.get("empresaId").asString())
                .containsExactlyInAnyOrder(EMPRESA_A.toString(), EMPRESA_B.toString());
        assertThat(recebidos).allSatisfy(h ->
                assertThat(Instant.parse(h.get("capturadoEm").asString())).isAfter(antes));
        assertThat(recebidos).filteredOn(h -> h.get("empresaId").asString().equals(EMPRESA_A.toString()))
                .allSatisfy(h -> assertThat(h.get("ultimaSequencia").asLong()).isEqualTo(ultima));
    }

    private UUID pendente(UUID empresa, String tipo) {
        UUID id = UUID.randomUUID();
        banco.sql("""
                        INSERT INTO outbox_event (id, empresa_id, sequencia, aggregate_type, aggregate_id, event_type,
                                                  payload, correlation_id, traceparent)
                        SELECT ?, ?, COALESCE(max(sequencia), 0) + 1, 'lancamento_caixa', ?, ?,
                               '{"valor": "10.00"}'::jsonb, 'correlacao-1',
                               '00-0af7651916cd43dd8448eb211c80319c-b7ad6b7169203331-01'
                        FROM outbox_event WHERE empresa_id = ?""")
                .params(id, empresa, UUID.randomUUID(), tipo, empresa).update();
        return id;
    }

    private String status(UUID id) {
        return banco.sql("SELECT status FROM outbox_event WHERE id = ?").param(id).query(String.class).single();
    }

    private static List<String> recebidas() {
        List<String> ids = new ArrayList<>();
        for (Message m; (m = ADMIN.receive(FILA, 2_000)) != null; ) {
            ids.add(m.getMessageProperties().getMessageId());
        }
        return ids;
    }
}
