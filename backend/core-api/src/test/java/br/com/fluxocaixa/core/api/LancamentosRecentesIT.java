package br.com.fluxocaixa.core.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.doReturn;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import br.com.fluxocaixa.core.IntegracaoBase;
import com.jayway.jsonpath.JsonPath;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class LancamentosRecentesIT extends IntegracaoBase {

    private final String joao = "operador-" + UUID.randomUUID();
    private final String tokenJoao = token(joao, EMPRESA_A, "OPERADOR");
    private final String gerenteA = token("gerente.a", EMPRESA_A, "GERENTE");

    @Test
    void operadorVeSoOsPropriosEGerenteVeOsDaEmpresa() throws Exception {
        String meu = registrarId(tokenJoao, CATEGORIA_A);
        String deOutro = registrarId(token("outro", EMPRESA_A, "OPERADOR"), CATEGORIA_A);
        String deOutraEmpresa = registrarId(token(joao, EMPRESA_B, "OPERADOR"), CATEGORIA_B);

        assertThat(ids(tokenJoao, "?size=100")).containsExactly(meu);
        assertThat(ids(gerenteA, "?size=100")).contains(meu, deOutro).doesNotContain(deOutraEmpresa);
        assertThat(ids(token("gerente.b", EMPRESA_B, "GERENTE"), "?size=100"))
                .contains(deOutraEmpresa).doesNotContain(meu, deOutro);
    }

    @Test
    void paginaDoMaisRecenteAoMaisAntigo() throws Exception {
        String primeiro = registrarId(tokenJoao, CATEGORIA_A);
        String segundo = registrarId(tokenJoao, CATEGORIA_A);
        String terceiro = registrarId(tokenJoao, CATEGORIA_A);

        assertThat(ids(tokenJoao, "?size=2")).containsExactly(terceiro, segundo);
        assertThat(ids(tokenJoao, "?size=2&page=1")).containsExactly(primeiro);
        mvc.perform(get("/v1/transactions?size=2").header("Authorization", "Bearer " + tokenJoao))
                .andExpect(jsonPath("$.has_next").value(true));
        mvc.perform(get("/v1/transactions?size=2&page=1").header("Authorization", "Bearer " + tokenJoao))
                .andExpect(jsonPath("$.has_next").value(false));
    }

    @Test
    void omiteRegistrosComMaisDe7Dias() throws Exception {
        registrarId(tokenJoao, CATEGORIA_A);
        doReturn(Instant.now().plus(Duration.ofDays(7)).plusSeconds(60)).when(relogio).instant();

        assertThat(ids(tokenJoao, "")).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(strings = {"?size=0", "?size=101", "?page=-1", "?page=x"})
    void recusaPaginacaoInvalida(String consulta) throws Exception {
        mvc.perform(get("/v1/transactions" + consulta).header("Authorization", "Bearer " + tokenJoao))
                .andExpect(status().isBadRequest());
    }

    private String registrarId(String token, UUID categoria) throws Exception {
        return JsonPath.read(mvc.perform(registrar(token, novaChave(), corpo("10.00", categoria)))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString(), "$.id");
    }

    private List<String> ids(String token, String consulta) throws Exception {
        return JsonPath.read(mvc.perform(get("/v1/transactions" + consulta).header("Authorization", "Bearer " + token))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString(), "$.items[*].id");
    }
}
