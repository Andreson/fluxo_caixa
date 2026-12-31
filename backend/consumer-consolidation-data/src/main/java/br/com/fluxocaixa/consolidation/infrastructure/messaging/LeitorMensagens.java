package br.com.fluxocaixa.consolidation.infrastructure.messaging;

import br.com.fluxocaixa.consolidation.infrastructure.messaging.exceptions.MensagemInvalidaException;
import br.com.fluxocaixa.events.ConsolidationHeartbeat;
import br.com.fluxocaixa.events.TransactionEvent;
import java.time.DateTimeException;
import java.time.ZoneId;
import java.util.List;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.springframework.stereotype.Component;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** Converte e valida as mensagens conforme contracts/events.schema.json. */
@Component
class LeitorMensagens {

    private static final Pattern VALOR = Pattern.compile("[0-9]{1,13}\\.[0-9]{2}");
    private static final List<String> TIPOS = List.of("ENTRADA", "SAIDA");

    private final JsonMapper json;

    LeitorMensagens(JsonMapper json) {
        this.json = json;
    }

    /** @return {@link TransactionEvent} ou {@link ConsolidationHeartbeat} */
    Object ler(byte[] corpo) {
        try {
            JsonNode no = json.readTree(corpo);
            exigir(no.path("schemaVersion").asInt(0) == 1, "versão de schema desconhecida");
            return switch (no.path("eventType").asString("")) {
                case TransactionEvent.RECORDED, TransactionEvent.REVERSED ->
                        validar(json.treeToValue(no, TransactionEvent.class));
                case ConsolidationHeartbeat.TYPE -> validar(json.treeToValue(no, ConsolidationHeartbeat.class));
                default -> throw new MensagemInvalidaException("tipo de evento desconhecido");
            };
        } catch (JacksonException e) {
            throw new MensagemInvalidaException("JSON inválido");
        }
    }

    private static TransactionEvent validar(TransactionEvent e) {
        exigir(Stream.of(e.eventId(), e.empresaId(), e.fusoHorario(), e.lancamentoId(), e.categoria(),
                e.meioPagamento(), e.tipo(), e.status(), e.valor(), e.dataLancamento(), e.criadoEm(), e.criadoPor())
                .allMatch(campo -> campo != null), "campo obrigatório ausente");
        exigir(e.categoria().id() != null && e.categoria().nome() != null && e.meioPagamento().codigo() != null,
                "campo obrigatório ausente");
        exigir(e.sequencia() > 0, "sequência inválida");
        exigir(TIPOS.contains(e.tipo()), "tipo inválido");
        exigir(VALOR.matcher(e.valor()).matches(), "valor inválido");
        exigir(TransactionEvent.REVERSED.equals(e.eventType()) == (e.estornoDeId() != null),
                "vínculo de estorno incoerente");
        try {
            ZoneId.of(e.fusoHorario());
        } catch (DateTimeException ex) {
            throw new MensagemInvalidaException("fuso inválido");
        }
        return e;
    }

    private static ConsolidationHeartbeat validar(ConsolidationHeartbeat h) {
        exigir(h.empresaId() != null && h.capturadoEm() != null && h.ultimaSequencia() >= 0, "heartbeat inválido");
        return h;
    }

    private static void exigir(boolean condicao, String motivo) {
        if (!condicao) {
            throw new MensagemInvalidaException(motivo);
        }
    }
}
