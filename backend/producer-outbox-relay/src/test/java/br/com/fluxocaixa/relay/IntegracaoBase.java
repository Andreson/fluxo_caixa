package br.com.fluxocaixa.relay;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.BooleanSupplier;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.MountableFile;

/** PostgreSQL e RabbitMQ reais, com os usuários e permissões de infra/. Compartilhados entre as classes. */
@SpringBootTest
abstract class IntegracaoBase {

    protected static final UUID EMPRESA_A = UUID.fromString("11111111-1111-4111-8111-111111111111");
    protected static final UUID EMPRESA_B = UUID.fromString("22222222-2222-4222-8222-222222222222");
    protected static final String FILA = "consolidation.transactions.q";
    protected static final RabbitTemplate ADMIN = RabbitDeTeste.admin();
    private static final Path RAIZ = Path.of(System.getProperty("raiz.projeto"));
    private static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer("postgres:17")
            .withCommand("postgres", "-c", "fsync=off", "-c", "wal_level=logical", "-c", "max_slot_wal_keep_size=1GB")
            .withEnv("CORE_MIGRACAO_PASSWORD", "teste")
            .withEnv("CORE_API_DB_PASSWORD", "teste")
            .withEnv("OUTBOX_RELAY_DB_PASSWORD", "teste")
            .withEnv("OUTBOX_CDC_DB_PASSWORD", "teste")
            .withCopyFileToContainer(script("init-usuarios.sh"), "/docker-entrypoint-initdb.d/init-usuarios.sh")
            .withCopyFileToContainer(script("usuario-cdc.sh"), "/docker-entrypoint-initdb.d/usuario-cdc.sh");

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

    protected final JdbcClient banco =
            JdbcClient.create(new DriverManagerDataSource(url(), "core_migracao", "teste"));
    protected final JdbcClient superusuario = JdbcClient.create(
            new DriverManagerDataSource(url(), POSTGRES.getUsername(), POSTGRES.getPassword()));

    @DynamicPropertySource
    static void propriedades(DynamicPropertyRegistry p) {
        p.add("OUTBOX_RELAY_DB_URL", IntegracaoBase::url);
        p.add("OUTBOX_RELAY_DB_PASSWORD", () -> "teste");
        p.add("RABBITMQ_HOST", RabbitDeTeste.CONTAINER::getHost);
        p.add("spring.rabbitmq.port", RabbitDeTeste::porta);
        p.add("OUTBOX_RELAY_RABBITMQ_PASSWORD", () -> "teste");
    }

    protected static String url() {
        return "jdbc:postgresql://%s:%d/fluxo_caixa".formatted(POSTGRES.getHost(), POSTGRES.getMappedPort(5432));
    }

    @BeforeEach
    void limpar() {
        banco.sql("UPDATE outbox_event SET status = 'PUBLISHED' WHERE status = 'PENDING'").update();
        banco.sql("UPDATE controle_heartbeat SET enviado_em = '-infinity'").update();
        ADMIN.execute(canal -> canal.queuePurge(FILA));
    }

    protected UUID pendente(UUID empresa, String tipo) {
        return pendente(banco, empresa, tipo);
    }

    protected static UUID pendente(JdbcClient conexao, UUID empresa, String tipo) {
        UUID id = UUID.randomUUID();
        conexao.sql("""
                        INSERT INTO outbox_event (id, empresa_id, sequencia, aggregate_type, aggregate_id, event_type,
                                                  payload, correlation_id, traceparent)
                        SELECT ?, ?, COALESCE(max(sequencia), 0) + 1, 'lancamento_caixa', ?, ?,
                               '{"valor": "10.00"}'::jsonb, 'correlacao-1',
                               '00-0af7651916cd43dd8448eb211c80319c-b7ad6b7169203331-01'
                        FROM outbox_event WHERE empresa_id = ?""")
                .params(id, empresa, UUID.randomUUID(), tipo, empresa).update();
        return id;
    }

    protected String status(UUID id) {
        return banco.sql("SELECT status FROM outbox_event WHERE id = ?").param(id).query(String.class).single();
    }

    protected long slots() {
        return banco.sql("SELECT count(*) FROM pg_replication_slots").query(Long.class).single();
    }

    protected long pendentes() {
        return banco.sql("SELECT count(*) FROM outbox_event WHERE status = 'PENDING'").query(Long.class).single();
    }

    /** Ids dos eventos de lançamento na fila; os heartbeats são descartados. */
    protected static List<String> recebidas() {
        List<String> ids = new ArrayList<>();
        for (Message m; (m = ADMIN.receive(FILA, 2_000)) != null; ) {
            if (!"consolidation.heartbeat".equals(m.getMessageProperties().getReceivedRoutingKey())) {
                ids.add(m.getMessageProperties().getMessageId());
            }
        }
        return ids;
    }

    protected static void esperar(String oQue, Duration limite, BooleanSupplier condicao) {
        long fim = System.nanoTime() + limite.toNanos();
        while (!condicao.getAsBoolean()) {
            if (System.nanoTime() > fim) {
                throw new AssertionError("Não aconteceu em " + limite + ": " + oQue);
            }
            try {
                Thread.sleep(50);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new IllegalStateException(e);
            }
        }
    }

    private static MountableFile script(String nome) {
        return MountableFile.forHostPath(RAIZ.resolve("infra/postgres").resolve(nome), 0755);
    }
}
