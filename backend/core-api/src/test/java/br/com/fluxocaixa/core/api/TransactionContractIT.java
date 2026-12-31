package br.com.fluxocaixa.core.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import br.com.fluxocaixa.core.IntegracaoBase;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.http.MediaType;
import org.yaml.snakeyaml.Yaml;

class TransactionContractIT extends IntegracaoBase {

    private final String token = operadorA();

    @Test
    void registraComTodosOsCamposDoContrato() throws Exception {
        mvc.perform(registrar(token, novaChave(), corpo("100.5", CATEGORIA_A)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.id").isNotEmpty())
                .andExpect(jsonPath("$.type").value("ENTRADA"))
                .andExpect(jsonPath("$.status").value("LIQUIDADO"))
                .andExpect(jsonPath("$.amount").value("100.50"))
                .andExpect(jsonPath("$.transaction_date").value(hoje().toString()))
                .andExpect(jsonPath("$.category.id").value(CATEGORIA_A.toString()))
                .andExpect(jsonPath("$.category.name").value("Vendas"))
                .andExpect(jsonPath("$.payment_method.code").value("PIX"))
                .andExpect(jsonPath("$.description").value("Venda de teste"))
                .andExpect(jsonPath("$.reversal_of_id").isEmpty())
                .andExpect(jsonPath("$.created_at").isNotEmpty())
                .andExpect(jsonPath("$.created_by").value("operador.a"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"-1.00", "10.999", "abc", "1e2", "12345678901234", ""})
    void valorForaDoFormatoRecebe400SemEcoarODado(String valor) throws Exception {
        mvc.perform(registrar(token, novaChave(), corpo(valor, CATEGORIA_A)))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.detail").value(containsString("amount")))
                .andExpect(jsonPath("$.correlation_id").isNotEmpty());
    }

    @Test
    void corpoInvalidoOuIncompletoRecebe400() throws Exception {
        mvc.perform(registrar(token, novaChave(), "{}")).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value(containsString("transaction_date")));
        mvc.perform(registrar(token, novaChave(), "{")).andExpect(status().isBadRequest());
        mvc.perform(registrar(token, novaChave(), corpo("10.00", CATEGORIA_A).replace("ENTRADA", "OUTRO")))
                .andExpect(status().isBadRequest())
                .andExpect(content().string(not(containsString("OUTRO"))));
        mvc.perform(registrar(token, novaChave(),
                        corpo("10.00", CATEGORIA_A).replace("Venda de teste", "x".repeat(201))))
                .andExpect(status().isBadRequest());
        mvc.perform(registrar(token, novaChave(),
                        corpo("10.00", CATEGORIA_A).replace("Venda de teste", "a\\u0000b")))
                .andExpect(status().isBadRequest());
    }

    @Test
    void chaveDeIdempotenciaEhObrigatoriaELimitada() throws Exception {
        mvc.perform(post("/v1/transactions").header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON).content(corpo("10.00", CATEGORIA_A)))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON));
        mvc.perform(registrar(token, "x".repeat(101), corpo("10.00", CATEGORIA_A)))
                .andExpect(status().isBadRequest());
        mvc.perform(registrar(token, " ", corpo("10.00", CATEGORIA_A))).andExpect(status().isBadRequest());
    }

    @Test
    void regrasDeNegocioRecebem422() throws Exception {
        recusa422("valor-invalido", corpo("0", CATEGORIA_A));
        recusa422("data-invalida", corpo("10.00", CATEGORIA_A, hoje().plusDays(1)));
        recusa422("data-invalida", corpo("10.00", CATEGORIA_A, hoje().minusDays(8)));
        recusa422("categoria-invalida", corpo("10.00", CATEGORIA_INATIVA));
        recusa422("categoria-invalida", corpo("10.00", CATEGORIA_B));
        recusa422("meio-pagamento-invalido",
                corpo("10.00", CATEGORIA_A).replace(PIX.toString(), "a0000000-0000-4000-8000-0000000000ff"));
    }

    private void recusa422(String codigo, String corpo) throws Exception {
        mvc.perform(registrar(token, novaChave(), corpo))
                .andExpect(status().is(422))
                .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.type").value("urn:fluxo-caixa:problema:" + codigo));
    }

    @Test
    void errosDoFrameworkTambemSeguemORfc7807() throws Exception {
        mvc.perform(registrar(token, novaChave(), "x").contentType(MediaType.TEXT_PLAIN))
                .andExpect(status().isUnsupportedMediaType())
                .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON));
        mvc.perform(get("/v1/inexistente").header("Authorization", "Bearer " + token))
                .andExpect(status().isNotFound())
                .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON));
    }

    @Test
    void listaCategoriasDaPropriaEmpresa() throws Exception {
        mvc.perform(get("/v1/categories").header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[*].id", hasItem(CATEGORIA_INATIVA.toString())))
                .andExpect(jsonPath("$[*].id", not(hasItem(CATEGORIA_B.toString()))));
        mvc.perform(get("/v1/categories?active=true").header("Authorization", "Bearer " + token))
                .andExpect(jsonPath("$[*].id", hasItem(CATEGORIA_A.toString())))
                .andExpect(jsonPath("$[*].id", not(hasItem(CATEGORIA_INATIVA.toString()))));
        mvc.perform(get("/v1/categories?active=talvez").header("Authorization", "Bearer " + token))
                .andExpect(status().isBadRequest());
    }

    @Test
    void listaMeiosDePagamento() throws Exception {
        mvc.perform(get("/v1/payment-methods").header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(7))
                .andExpect(jsonPath("$[*].code", hasItem("PIX")));
    }

    /** Compara a API gerada com o contrato da spec: rotas, códigos de resposta e campos. */
    @Test
    @SuppressWarnings("unchecked")
    void openApiGeradoCobreOContrato() throws Exception {
        Map<String, Object> contrato = new Yaml().load(Files.readString(Path.of(
                System.getProperty("raiz.projeto"), "specs/001-fluxo-caixa-diario/contracts/core-api.yaml")));
        Map<String, Object> gerado = new Yaml().load(
                mvc.perform(get("/v3/api-docs.yaml")).andExpect(status().isOk())
                        .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8));

        for (String[] op : new String[][] {
            {"/v1/transactions", "post"}, {"/v1/transactions", "get"},
            {"/v1/transactions/{id}/reverse", "post"}, {"/v1/categories", "post"},
            {"/v1/categories/{id}/deactivate", "post"}, {"/v1/categories", "get"}, {"/v1/payment-methods", "get"}}) {
            Set<String> esperados = ((Map<String, Object>) no(contrato, "paths", op[0], op[1], "responses")).keySet();
            assertThat(((Map<String, Object>) no(gerado, "paths", op[0], op[1], "responses")).keySet())
                    .as("%s %s", op[1], op[0]).containsAll(esperados);
        }
        for (String schema : new String[] {"TransactionRequest", "Transaction", "Category", "PaymentMethod", "Problem"}) {
            assertThat(((Map<String, Object>) no(gerado, "components", "schemas", schema, "properties")).keySet())
                    .as(schema).containsExactlyInAnyOrderElementsOf(
                            ((Map<String, Object>) no(contrato, "components", "schemas", schema, "properties")).keySet());
        }
    }

    @SuppressWarnings("unchecked")
    private static Object no(Map<String, Object> raiz, String... caminho) {
        Object atual = raiz;
        for (String parte : caminho) {
            atual = ((Map<String, Object>) atual).get(parte);
            assertThat(atual).as(String.join(" > ", caminho)).isNotNull();
        }
        return atual;
    }
}
