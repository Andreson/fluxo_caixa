package br.com.fluxocaixa.core.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import br.com.fluxocaixa.core.IntegracaoBase;
import com.jayway.jsonpath.JsonPath;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.test.context.TestPropertySource;

/** Como na AWS: rastreamento ligado e, aqui, com o coletor fora do ar. O registro não pode depender dele. */
@TestPropertySource(properties = {
        "OTEL_TRACING_ENABLED=true", "OTEL_EXPORTER_OTLP_ENDPOINT=http://127.0.0.1:1", "OTEL_SAMPLING_PROBABILITY=1.0"})
class RastreamentoLigadoIT extends IntegracaoBase {

    @Test
    void registraEMantemOTraceDeOrigemComUmSpanNovo() throws Exception {
        String trace = "4bf92f3577b34da6a3ce929d0e0e4736";
        String span = "00f067aa0ba902b7";
        String resposta = mvc.perform(registrar(operadorA(), novaChave(), corpo("10.00", CATEGORIA_A))
                        .header("traceparent", "00-" + trace + "-" + span + "-01"))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();

        String gravado = banco().sql("SELECT traceparent FROM outbox_event WHERE aggregate_id = ?")
                .param(UUID.fromString(JsonPath.read(resposta, "$.id"))).query(String.class).single();
        assertThat(gravado).matches("00-" + trace + "-[0-9a-f]{16}-01").doesNotContain(span);
    }
}
