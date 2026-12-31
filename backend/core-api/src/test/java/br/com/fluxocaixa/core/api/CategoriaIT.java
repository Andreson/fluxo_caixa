package br.com.fluxocaixa.core.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import br.com.fluxocaixa.core.IntegracaoBase;
import com.jayway.jsonpath.JsonPath;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;

class CategoriaIT extends IntegracaoBase {

    private final String operadorA = operadorA();
    private final String operadorB = token("operador.b", EMPRESA_B, "OPERADOR");
    private final String nome = "Água " + UUID.randomUUID();

    @Test
    void criaUsaEInativa() throws Exception {
        String id = JsonPath.read(criar(operadorA, "  " + nome + " ")
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.name").value(nome))
                .andExpect(jsonPath("$.active").value(true))
                .andReturn().getResponse().getContentAsString(), "$.id");
        UUID categoria = UUID.fromString(id);
        mvc.perform(registrar(operadorA, novaChave(), corpo("1.00", categoria))).andExpect(status().isCreated());

        inativar(operadorA, id).andExpect(status().isNoContent());
        inativar(operadorA, id).andExpect(status().isNoContent());

        mvc.perform(registrar(operadorA, novaChave(), corpo("1.00", categoria))).andExpect(status().is(422));
        assertThat(banco().sql("SELECT acao FROM log_auditoria WHERE entidade_id = ? ORDER BY executado_em")
                .param(categoria).query(String.class).list()).containsExactly("CRIACAO", "INATIVACAO");
    }

    @Test
    void nomeEhUnicoPorEmpresaMesmoInativo() throws Exception {
        String id = JsonPath.read(criar(operadorA, nome).andReturn().getResponse().getContentAsString(), "$.id");

        criar(operadorA, nome.toUpperCase()).andExpect(status().isConflict())
                .andExpect(jsonPath("$.type").value("urn:fluxo-caixa:problema:categoria-duplicada"));
        inativar(operadorA, id);
        criar(operadorA, nome).andExpect(status().isConflict());
        criar(operadorB, nome).andExpect(status().isCreated());
    }

    @Test
    void naoInativaCategoriaDeOutraEmpresaNemInexistente() throws Exception {
        inativar(operadorB, CATEGORIA_A.toString()).andExpect(status().isNotFound());
        inativar(operadorA, UUID.randomUUID().toString()).andExpect(status().isNotFound());

        assertThat(banco().sql("SELECT ativo FROM categoria WHERE id = ?")
                .param(CATEGORIA_A).query(Boolean.class).single()).isTrue();
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "  ", "a\\u0000b"})
    void recusaNomeInvalido(String invalido) throws Exception {
        criar(operadorA, invalido).andExpect(status().isBadRequest());
        criar(operadorA, "x".repeat(121)).andExpect(status().isBadRequest());
    }

    private ResultActions criar(String token, String nome) throws Exception {
        return mvc.perform(post("/v1/categories").header("Authorization", "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"%s\"}".formatted(nome)));
    }

    private ResultActions inativar(String token, String id) throws Exception {
        return mvc.perform(post("/v1/categories/{id}/deactivate", id).header("Authorization", "Bearer " + token));
    }
}
