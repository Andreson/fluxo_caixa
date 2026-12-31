package br.com.fluxocaixa.core.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.doReturn;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import br.com.fluxocaixa.core.IntegracaoBase;
import com.jayway.jsonpath.JsonPath;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletResponse;

class IdempotenciaIT extends IntegracaoBase {

    private final String token = operadorA();
    private final String chave = novaChave();

    @Test
    void reenvioIgualDevolveOOriginal() throws Exception {
        String id = id(enviar("100.00"), 201);

        assertThat(id(enviar("100.00"), 200)).isEqualTo(id);
        assertThat(id(enviar("100"), 200)).as("mesmo valor, outra escrita").isEqualTo(id);
        assertThat(gravados()).isEqualTo(1);
    }

    @Test
    void mesmaChaveComOutrosDadosEhConflito() throws Exception {
        id(enviar("100.00"), 201);

        mvc.perform(registrar(token, chave, corpo("100.01", CATEGORIA_A)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.type").value("urn:fluxo-caixa:problema:chave-reutilizada"));
        assertThat(gravados()).isEqualTo(1);
    }

    @Test
    void chavePertenceAEmpresa() throws Exception {
        id(enviar("100.00"), 201);

        mvc.perform(registrar(token("operador.b", EMPRESA_B, "OPERADOR"), chave, corpo("7.00", CATEGORIA_B)))
                .andExpect(status().isCreated());
    }

    @Test
    void reenvioComDataJaForaDaJanelaDevolveOOriginal() throws Exception {
        String corpo = corpo("100.00", CATEGORIA_A);
        String id = id(mvc.perform(registrar(token, chave, corpo)).andReturn().getResponse(), 201);
        doReturn(Instant.now().plus(Duration.ofDays(8))).when(relogio).instant();

        assertThat(id(mvc.perform(registrar(token, chave, corpo)).andReturn().getResponse(), 200)).isEqualTo(id);
        mvc.perform(registrar(token, novaChave(), corpo)).andExpect(status().is(422));
    }

    @Test
    void enviosSimultaneosGravamUmSo() throws Exception {
        Callable<MockHttpServletResponse> envio = () -> enviar("55.00");
        List<Integer> codigos = new ArrayList<>();
        List<String> ids = new ArrayList<>();
        try (ExecutorService executor = Executors.newFixedThreadPool(8)) {
            for (Future<MockHttpServletResponse> f : executor.invokeAll(java.util.Collections.nCopies(8, envio))) {
                codigos.add(f.get().getStatus());
                ids.add(JsonPath.read(f.get().getContentAsString(), "$.id"));
            }
        }

        assertThat(codigos).containsOnlyOnce(201).containsOnly(200, 201);
        assertThat(ids).containsOnly(ids.getFirst());
        assertThat(gravados()).isEqualTo(1);
    }

    private MockHttpServletResponse enviar(String valor) throws Exception {
        return mvc.perform(registrar(token, chave, corpo(valor, CATEGORIA_A))).andReturn().getResponse();
    }

    private static String id(MockHttpServletResponse resposta, int codigo) throws Exception {
        assertThat(resposta.getStatus()).isEqualTo(codigo);
        return JsonPath.read(resposta.getContentAsString(), "$.id");
    }

    private long gravados() {
        return banco().sql("SELECT count(*) FROM lancamento_caixa WHERE empresa_id = ? AND chave_idempotencia = ?")
                .params(EMPRESA_A, chave).query(Long.class).single();
    }
}
