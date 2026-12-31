package br.com.fluxocaixa.relay;

import static org.assertj.core.api.Assertions.assertThat;

import br.com.fluxocaixa.relay.application.usecases.PublicarHeartbeat;
import br.com.fluxocaixa.relay.application.usecases.PublicarOutbox;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;
import org.springframework.amqp.core.Message;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

@SpringBootTest(properties = "app.relay.agendamento=false")
class OutboxRelayIT extends IntegracaoBase {

    @Autowired
    private PublicarOutbox outbox;

    @Autowired
    private PublicarHeartbeat heartbeat;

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
        assertThat(recebidos).allSatisfy(h -> assertThat(h.get("razaoSocial").asString()).isNotBlank());
        assertThat(recebidos).filteredOn(h -> h.get("empresaId").asString().equals(EMPRESA_A.toString()))
                .allSatisfy(h -> assertThat(h.get("ultimaSequencia").asLong()).isEqualTo(ultima));
    }

    @Test
    void variasInstanciasEnviamUmSoHeartbeatPorCiclo() {
        List<Boolean> enviou = IntStream.range(0, 4)
                .mapToObj(i -> CompletableFuture.supplyAsync(heartbeat::executar)).toList()
                .stream().map(CompletableFuture::join).toList();

        assertThat(enviou).containsOnlyOnce(true);
        int recebidos = 0;
        while (ADMIN.receive(FILA, 1_000) != null) {
            recebidos++;
        }
        assertThat(recebidos).as("um por empresa").isEqualTo(2);
    }
}
