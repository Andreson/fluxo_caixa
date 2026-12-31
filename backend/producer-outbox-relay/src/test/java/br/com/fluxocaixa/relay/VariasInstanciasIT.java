package br.com.fluxocaixa.relay;

import static org.assertj.core.api.Assertions.assertThat;

import br.com.fluxocaixa.relay.application.dto.TipoOutbox;
import java.io.IOException;
import java.net.ServerSocket;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.boot.test.context.SpringBootTest;

/** Executa o jar em processos separados, como as réplicas em produção. */
@SpringBootTest(properties = "app.relay.agendamento=false")
class VariasInstanciasIT extends IntegracaoBase {

    private static final int EVENTOS = 6_000;
    private static final Path JAR = Path.of(System.getProperty("raiz.projeto"),
            "backend/producer-outbox-relay/target/producer-outbox-relay.jar");
    private static final HttpClient HTTP = HttpClient.newHttpClient();

    private record Instancia(Process processo, int porta) {
        double publicados() {
            return consultar(porta, "prometheus").lines().filter(l -> l.startsWith("outbox_publicados_total"))
                    .mapToDouble(l -> Double.parseDouble(l.substring(l.lastIndexOf(' ') + 1))).sum();
        }

        boolean pronta() {
            return consultar(porta, "health/readiness").contains("\"UP\"");
        }
    }

    @ParameterizedTest
    @EnumSource(TipoOutbox.class)
    void tresProcessosDividemOTrabalhoESobrevivemAQuedaDeUm(TipoOutbox tipo) throws Exception {
        List<Instancia> instancias = new ArrayList<>();
        try {
            instancias.add(iniciar(tipo));
            esperar("primeira pronta", Duration.ofSeconds(60), instancias.getFirst()::pronta);
            long uma = medirVazao();
            instancias.add(iniciar(tipo));
            instancias.add(iniciar(tipo));
            for (Instancia i : instancias) {
                esperar("instância pronta", Duration.ofSeconds(60), i::pronta);
            }
            ADMIN.execute(canal -> canal.queuePurge(FILA));
            double antes = instancias.getFirst().publicados();
            long tres = medirVazao();
            System.out.printf("VAZAO %s: 1 instância = %d eventos/s; 3 instâncias = %d eventos/s%n", tipo, uma, tres);

            assertThat(instancias.getFirst().publicados() - antes).as("a primeira não faz tudo").isLessThan(EVENTOS);
            assertThat(instancias).allSatisfy(i -> assertThat(i.publicados()).as("todas trabalham").isPositive());
            assertThat(recebidas()).as("sem falta e sem repetição").hasSize(EVENTOS).doesNotHaveDuplicates();

            inserir(EVENTOS);
            instancias.get(1).processo().destroyForcibly().waitFor();
            esperar("as outras terminam", Duration.ofMinutes(2), () -> pendentes() == 0);

            // A instância derrubada pode ter publicado sem registrar: repetição é aceita, falta não.
            assertThat(new HashSet<>(recebidas())).hasSize(EVENTOS);
        } finally {
            for (Instancia i : instancias) {
                i.processo().destroyForcibly().waitFor();
            }
            esperar("slots removidos", Duration.ofSeconds(60), () -> slots() == 0);
        }
    }

    private long medirVazao() {
        inserir(EVENTOS);
        long inicio = System.nanoTime();
        esperar("lote publicado", Duration.ofMinutes(2), () -> pendentes() == 0);
        return EVENTOS * 1_000_000_000L / (System.nanoTime() - inicio);
    }

    private void inserir(int quantidade) {
        banco.sql("""
                        INSERT INTO outbox_event (id, empresa_id, sequencia, aggregate_type, aggregate_id, event_type,
                                                  payload, correlation_id, traceparent)
                        SELECT gen_random_uuid(), ?, (SELECT COALESCE(max(sequencia), 0) FROM outbox_event WHERE empresa_id = ?) + n,
                               'lancamento_caixa', gen_random_uuid(), 'TransactionRecorded', '{"valor": "10.00"}'::jsonb,
                               'correlacao-1', '00-0af7651916cd43dd8448eb211c80319c-b7ad6b7169203331-01'
                        FROM generate_series(1, ?) n""")
                .params(EMPRESA_A, EMPRESA_A, quantidade).update();
    }

    private static Instancia iniciar(TipoOutbox tipo) throws IOException {
        int porta;
        try (ServerSocket livre = new ServerSocket(0)) {
            porta = livre.getLocalPort();
        }
        ProcessBuilder comando = new ProcessBuilder(
                Path.of(System.getProperty("java.home"), "bin/java").toString(), "-jar", JAR.toString());
        comando.environment().putAll(Map.of(
                "OUTBOX_TYPE", tipo.name(),
                "OUTBOX_RELAY_DB_URL", url(), "OUTBOX_RELAY_DB_PASSWORD", "teste", "OUTBOX_CDC_DB_PASSWORD", "teste",
                "RABBITMQ_HOST", RabbitDeTeste.CONTAINER.getHost(),
                "SPRING_RABBITMQ_PORT", String.valueOf(RabbitDeTeste.porta()),
                "OUTBOX_RELAY_RABBITMQ_PASSWORD", "teste",
                "SERVER_PORT", String.valueOf(porta), "SERVER_ADDRESS", "127.0.0.1"));
        comando.redirectErrorStream(true).redirectOutput(
                JAR.resolveSibling("instancia-" + tipo + "-" + porta + ".log").toFile());
        return new Instancia(comando.start(), porta);
    }

    private static String consultar(int porta, String caminho) {
        try {
            return HTTP.send(HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + porta + "/actuator/" + caminho))
                    .timeout(Duration.ofSeconds(5)).build(), HttpResponse.BodyHandlers.ofString()).body();
        } catch (IOException e) {
            return "";
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return "";
        }
    }
}
