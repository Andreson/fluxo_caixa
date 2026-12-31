package br.com.fluxocaixa.consolidation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import br.com.fluxocaixa.events.TransactionEvent;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.MessageProperties;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.beans.factory.annotation.Autowired;
import tools.jackson.databind.json.JsonMapper;

class FalhasConsumoIT extends ConsolidacaoBase {

    private static final String DLQ = "consolidation.transactions.dlq";
    private static final String ESPERA_5S = "consolidation.transactions.retry.5s.q";
    private static final RabbitTemplate ADMIN = RabbitDeTeste.admin();

    @Autowired
    private JsonMapper json;

    @BeforeEach
    void limpar() {
        ADMIN.execute(canal -> canal.queuePurge(DLQ));
        ADMIN.execute(canal -> canal.queuePurge(ESPERA_5S));
    }

    @Test
    void mensagemInvalidaEsperaNovaTentativaSemBloquearAsDemais() {
        UUID empresa = UUID.randomUUID();
        publicar("{\"schemaVersion\":1,\"eventType\":\"Desconhecido\"}", null);
        publicar(json.writeValueAsString(lancamento(empresa, 1, "ENTRADA", "5.00", DIA)), null);

        Message aguardando = ADMIN.receive(ESPERA_5S, 4_000);
        assertThat(aguardando).isNotNull();
        assertThat(aguardando.getMessageProperties().<Integer>getHeader("x-tentativas")).isEqualTo(1);
        await().atMost(Duration.ofSeconds(10)).until(() -> saldos(empresa).size() == 1);
    }

    @Test
    void naQuintaFalhaAMensagemVaiParaADlq() {
        publicar("não é json", 4);

        Message descartada = ADMIN.receive(DLQ, 10_000);
        assertThat(descartada).isNotNull();
        assertThat(new String(descartada.getBody(), StandardCharsets.UTF_8)).isEqualTo("não é json");
        assertThat(descartada.getMessageProperties().<Integer>getHeader("x-tentativas")).isEqualTo(5);
    }

    @Test
    void mongoForaDoArNaoPerdeMensagens() throws InterruptedException {
        UUID empresa = UUID.randomUUID();
        RabbitDeTeste.pausar(MongoDeTeste.CONTAINER);
        try {
            for (int i = 1; i <= 10; i++) {
                TransactionEvent e = lancamento(empresa, i, "ENTRADA", "1.10", DIA);
                publicar(json.writeValueAsString(e), null);
            }
            // Tempo para as entregas falharem pelo menos uma vez.
            Thread.sleep(5_000);
        } finally {
            RabbitDeTeste.retomar(MongoDeTeste.CONTAINER);
        }

        await().atMost(Duration.ofSeconds(60)).ignoreExceptions().untilAsserted(() ->
                assertThat(saldos(empresa)).singleElement().satisfies(d -> {
                    assertThat(d.getLong("quantidadeLancamentos")).isEqualTo(10);
                    assertThat(decimal(d, "saldoFechamento")).isEqualByComparingTo("11.00");
                }));
        assertThat(ADMIN.receive(DLQ, 500)).isNull();
    }

    private static void publicar(String corpo, Integer tentativas) {
        MessageProperties p = new MessageProperties();
        p.setHeader("correlation_id", "teste");
        if (tentativas != null) {
            p.setHeader("x-tentativas", tentativas);
        }
        ADMIN.send("cashflow.events", "transaction.recorded",
                new Message(corpo.getBytes(StandardCharsets.UTF_8), p));
    }
}
