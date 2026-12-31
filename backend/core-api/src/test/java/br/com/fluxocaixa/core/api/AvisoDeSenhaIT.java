package br.com.fluxocaixa.core.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.http.HttpMethod.DELETE;
import static org.springframework.http.HttpMethod.GET;
import static org.springframework.http.HttpMethod.POST;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import br.com.fluxocaixa.core.IdentidadeBase;
import br.com.fluxocaixa.core.domain.model.PerfilAcesso;
import com.jayway.jsonpath.JsonPath;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class AvisoDeSenhaIT extends IdentidadeBase {

    private static final String ROTA = "/v1/me/password-notice";

    @Test
    void avisaSoOUsuarioAteEleConfirmar() throws Exception {
        Conta autor = gerente(EMPRESA_A);
        Conta alvo = operador(EMPRESA_A);
        mvc.perform(chamar(GET, ROTA, alvo.token())).andExpect(status().isNoContent());

        mvc.perform(chamar(POST, "/v1/users/" + alvo.id() + "/temporary-password", autor.token()))
                .andExpect(status().isOk());

        mvc.perform(chamar(GET, ROTA, alvo.token()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.reset_by").value(autor.usuario()))
                .andExpect(jsonPath("$.reset_at").exists());
        mvc.perform(chamar(GET, ROTA, autor.token())).andExpect(status().isNoContent());

        for (int i = 0; i < 2; i++) {
            mvc.perform(chamar(DELETE, ROTA, alvo.token())).andExpect(status().isNoContent());
        }
        mvc.perform(chamar(GET, ROTA, alvo.token())).andExpect(status().isNoContent());
        // Confirmar não prova que a senha foi trocada: a validade continua sendo conferida.
        assertThat(situacaoDaSenha(alvo.id())).isEqualTo("PENDENTE");
    }

    @Test
    void cadastroNaoGeraAviso() throws Exception {
        String usuario = nomeLivre();
        String criado = mvc.perform(chamar(POST, "/v1/users", gerente(EMPRESA_A).token()).content("""
                        {"name":"Ana Souza","username":"%s","email":"%s@teste.local","role":"OPERADOR"}"""
                        .formatted(usuario, usuario)))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        Conta nova = new Conta(UUID.fromString(JsonPath.read(criado, "$.user.id")), usuario, EMPRESA_A, PerfilAcesso.OPERADOR);

        mvc.perform(chamar(GET, ROTA, nova.token())).andExpect(status().isNoContent());
    }
}
