package br.com.fluxocaixa.consolidation.infrastructure.messaging;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import br.com.fluxocaixa.consolidation.infrastructure.messaging.exceptions.MensagemInvalidaException;
import br.com.fluxocaixa.events.ConsolidationHeartbeat;
import br.com.fluxocaixa.events.TransactionEvent;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import tools.jackson.databind.json.JsonMapper;

class LeitorMensagensTest {

    private static final String EVENTO = """
            {"eventId":"e1000000-0000-4000-8000-000000000001","eventType":"TransactionRecorded","schemaVersion":1,
             "correlationId":"c","empresaId":"11111111-1111-4111-8111-111111111111","fusoHorario":"America/Sao_Paulo",
             "sequencia":7,"lancamentoId":"a1000000-0000-4000-8000-000000000001","estornoDeId":null,
             "categoria":{"id":"c1000000-0000-4000-8000-000000000001","nome":"Vendas"},
             "meioPagamento":{"codigo":"PIX","descricao":"Pix"},"tipo":"ENTRADA","status":"LIQUIDADO",
             "descricao":null,"valor":"10.50","dataLancamento":"2026-12-10","criadoEm":"2026-12-10T12:00:00Z",
             "criadoPor":"operador.a"}""";

    private final LeitorMensagens leitor = new LeitorMensagens(JsonMapper.shared());

    @Test
    void leLancamentoEHeartbeat() {
        assertThat(ler(EVENTO)).isInstanceOfSatisfying(TransactionEvent.class,
                e -> assertThat(e.valor()).isEqualTo("10.50"));
        assertThat(ler("""
                {"eventType":"ConsolidationHeartbeat","schemaVersion":1,"ultimaSequencia":3,
                 "empresaId":"11111111-1111-4111-8111-111111111111","capturadoEm":"2026-12-10T12:00:00Z"}"""))
                .isInstanceOf(ConsolidationHeartbeat.class);
    }

    @ParameterizedTest
    @CsvSource(quoteCharacter = '`', value = {
        "`\"schemaVersion\":1`, `\"schemaVersion\":2`",
        "`TransactionRecorded`, `Outro`",
        "`TransactionRecorded`, `TransactionReversed`",
        "`\"10.50\"`, `\"-10.50\"`",
        "`\"10.50\"`, `\"10.5\"`",
        "`\"ENTRADA\"`, `\"OUTRO\"`",
        "`\"sequencia\":7`, `\"sequencia\":0`",
        "`America/Sao_Paulo`, `Fuso/Inexistente`",
        "`\"2026-12-10\"`, `null`",
        "`\"2026-12-10\"`, `\"10/12/2026\"`",
    })
    void recusaMensagemForaDoContrato(String de, String para) {
        assertThatThrownBy(() -> ler(EVENTO.replace(de, para))).isInstanceOf(MensagemInvalidaException.class);
    }

    @Test
    void recusaCorpoQueNaoEJsonSemExporOConteudo() {
        assertThatThrownBy(() -> ler("segredo")).isInstanceOf(MensagemInvalidaException.class)
                .hasMessage("JSON inválido");
        assertThatThrownBy(() -> ler("")).isInstanceOf(MensagemInvalidaException.class);
    }

    private Object ler(String corpo) {
        return leitor.ler(corpo.getBytes(StandardCharsets.UTF_8));
    }
}
