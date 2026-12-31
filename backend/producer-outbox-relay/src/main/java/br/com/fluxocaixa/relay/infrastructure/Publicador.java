package br.com.fluxocaixa.relay.infrastructure;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.MessageProperties;
import org.springframework.amqp.rabbit.connection.CorrelationData;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.stereotype.Component;

/** Publica no exchange de eventos. Só considera entregue o que o RabbitMQ confirmou e roteou. */
@Component
public class Publicador {

    private static final String EXCHANGE = "cashflow.events";

    private final RabbitTemplate rabbit;

    public Publicador(RabbitTemplate rabbit) {
        this.rabbit = rabbit;
    }

    /** @throws org.springframework.amqp.AmqpException se não houver conexão */
    public CorrelationData enviar(String routingKey, UUID id, String json, Map<String, String> headers) {
        MessageProperties propriedades = new MessageProperties();
        propriedades.setContentType(MessageProperties.CONTENT_TYPE_JSON);
        propriedades.setMessageId(id.toString());
        headers.forEach(propriedades::setHeader);
        Message mensagem = new Message(json.getBytes(StandardCharsets.UTF_8), propriedades);
        CorrelationData confirmacao = new CorrelationData(id.toString());
        rabbit.send(EXCHANGE, routingKey, mensagem, confirmacao);
        return confirmacao;
    }

    public static boolean confirmado(CorrelationData envio, Instant limite) {
        long espera = Math.max(0, Duration.between(Instant.now(), limite).toMillis());
        try {
            return envio.getFuture().get(espera, TimeUnit.MILLISECONDS).ack() && envio.getReturned() == null;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return false;
        } catch (Exception e) {
            return false;
        }
    }
}
