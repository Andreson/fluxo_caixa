package br.com.fluxocaixa.relay;

import static org.assertj.core.api.Assertions.assertThat;

import br.com.fluxocaixa.relay.application.dto.TipoOutbox;
import br.com.fluxocaixa.relay.application.usecases.EstrategiaOutbox;
import br.com.fluxocaixa.relay.application.usecases.PublicarOutbox;
import br.com.fluxocaixa.relay.infrastructure.cdc.OutboxCdc;
import br.com.fluxocaixa.relay.infrastructure.cdc.model.CdcProperties;
import br.com.fluxocaixa.relay.infrastructure.schedule.OutboxSchedule;
import io.micrometer.core.instrument.MeterRegistry;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.amqp.core.Message;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.health.contributor.HealthIndicator;
import org.springframework.boot.health.contributor.Status;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.scheduling.TaskScheduler;
import org.springframework.test.annotation.DirtiesContext;

/** Garantias que os dois modos precisam cumprir, com a aplicação completa em execução. */
@DirtiesContext
abstract class GarantiasOutbox extends IntegracaoBase {

    protected static final Duration LIMITE = Duration.ofSeconds(60);

    @Autowired
    protected EstrategiaOutbox estrategia;

    @Autowired
    protected PublicarOutbox publicar;

    @Autowired
    protected TaskScheduler agendador;

    @Autowired
    protected JdbcClient jdbc;

    @Autowired
    private MeterRegistry metricas;

    @Autowired
    private HealthIndicator outboxHealthIndicator;

    abstract TipoOutbox tipoEsperado();

    @BeforeEach
    void iniciar() {
        estrategia.start();
        esperar("modo pronto", LIMITE, estrategia::pronta);
    }

    @Test
    void usaOModoConfigurado() {
        assertThat(estrategia.tipo()).isEqualTo(tipoEsperado());
        assertThat(outboxHealthIndicator.health().getStatus()).isEqualTo(Status.UP);
        estrategia.stop();
        assertThat(outboxHealthIndicator.health().getStatus()).isEqualTo(Status.DOWN);
    }

    @Test
    void aMensagemEAMesmaNosDoisModos() {
        UUID id = pendente(EMPRESA_A, "TransactionReversed");

        Message m = proximoEvento();

        assertThat(m.getMessageProperties().getMessageId()).isEqualTo(id.toString());
        assertThat(m.getMessageProperties().getReceivedRoutingKey()).isEqualTo("transaction.reversed");
        assertThat(m.getMessageProperties().getContentType()).isEqualTo("application/json");
        assertThat(m.getMessageProperties().<String>getHeader("correlation_id")).isEqualTo("correlacao-1");
        assertThat(m.getMessageProperties().<String>getHeader("traceparent")).startsWith("00-");
        assertThat(new String(m.getBody(), StandardCharsets.UTF_8)).isEqualTo("{\"valor\": \"10.00\"}");
        esperar("evento publicado", LIMITE, () -> status(id).equals("PUBLISHED"));
    }

    @Test
    void medeAEsperaDoEventoPendenteMaisAntigo() {
        estrategia.stop();
        UUID id = pendente(EMPRESA_A, "TransactionRecorded");
        banco.sql("UPDATE outbox_event SET created_at = now() - interval '90 seconds' WHERE id = ?").param(id).update();

        assertThat(metricas.get("outbox.espera").gauge().value()).isBetween(90.0, 120.0);

        estrategia.start();
        esperar("evento publicado", LIMITE, () -> pendentes() == 0);
        assertThat(metricas.get("outbox.espera").gauge().value()).isZero();
    }

    @Test
    void milEventosComParadaDoServicoEDoRabbitMqNaoSePerdem() {
        List<String> ids = new ArrayList<>(registrar(400));
        estrategia.stop();
        ids.addAll(registrar(300));
        estrategia.start();
        RabbitDeTeste.pausar(RabbitDeTeste.CONTAINER);
        try {
            ids.addAll(registrar(300)); // o registro não depende da mensageria
        } finally {
            RabbitDeTeste.retomar(RabbitDeTeste.CONTAINER);
        }

        esperar("todos publicados", Duration.ofMinutes(2), () -> pendentes() == 0);
        // Pode haver repetição (ao menos uma vez), nunca falta nem sobra.
        assertThat(new HashSet<>(recebidas())).isEqualTo(new HashSet<>(ids));
    }

    @Test
    void eventoInvalidoNaoTravaOsDemais() {
        UUID invalido = pendente(EMPRESA_A, "TipoDesconhecido");
        List<String> validos = registrar(20);

        esperar("válidos publicados", LIMITE, () -> pendentes() == 0);

        assertThat(status(invalido)).isEqualTo("FAILED");
        assertThat(recebidas()).containsExactlyInAnyOrderElementsOf(validos);
        banco.sql("UPDATE outbox_event SET status = 'PUBLISHED' WHERE id = ?").param(invalido).update();
    }

    @Test
    void trocarDeModoPublicaOQueFicouPendente() {
        estrategia.stop();
        List<String> ids = new ArrayList<>(registrar(150));
        EstrategiaOutbox outro = tipoEsperado() == TipoOutbox.CDC
                ? new OutboxSchedule(publicar, agendador) : new OutboxCdc(publicar, agendador, cdc(), jdbc);
        outro.start();
        try {
            esperar("pendentes publicados pelo outro modo", LIMITE, () -> pendentes() == 0);
            // Atualização gradual: os dois modos convivem por alguns instantes.
            estrategia.start();
            ids.addAll(registrar(150));
            esperar("publicados com os dois modos", LIMITE, () -> pendentes() == 0);
        } finally {
            outro.stop();
        }
        assertThat(recebidas()).containsExactlyInAnyOrderElementsOf(ids);
    }

    protected List<String> registrar(int quantidade) {
        List<String> ids = new ArrayList<>();
        for (int i = 0; i < quantidade; i++) {
            ids.add(pendente(i % 2 == 0 ? EMPRESA_A : EMPRESA_B, "TransactionRecorded").toString());
        }
        return ids;
    }

    protected static CdcProperties cdc() {
        return new CdcProperties(url(), "outbox_cdc", "teste");
    }

    protected static Message proximoEvento() {
        for (Message m; (m = ADMIN.receive(FILA, 15_000)) != null; ) {
            if (!"consolidation.heartbeat".equals(m.getMessageProperties().getReceivedRoutingKey())) {
                return m;
            }
        }
        throw new AssertionError("Nenhum evento recebido");
    }
}
