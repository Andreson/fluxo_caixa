package br.com.fluxocaixa.core.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.http.HttpMethod.POST;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import br.com.fluxocaixa.core.IdentidadeBase;
import java.util.List;
import org.junit.jupiter.api.Test;

class UsuarioReabilitarIT extends IdentidadeBase {

    @Test
    void reabilitaComOMesmoPerfilESenhaEPodeSerRepetida() throws Exception {
        Conta autor = gerente(EMPRESA_A);
        Conta alvo = operador(EMPRESA_A);
        criarSenhaPropria(alvo.id(), "MinhaSenha2345");
        provedor.alterarSituacao(alvo.id(), false);

        for (int i = 0; i < 2; i++) {
            mvc.perform(chamar(POST, "/v1/users/" + alvo.id() + "/enable", autor.token()))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.status").value("ATIVO"))
                    .andExpect(jsonPath("$.role").value("OPERADOR"));
        }

        assertThat((List<?>) claims(entrar(alvo.usuario(), "MinhaSenha2345")).get("roles"))
                .anyMatch("OPERADOR"::equals).noneMatch("GERENTE"::equals);
        assertThat(auditoria(alvo.id())).containsExactly("REABILITACAO_PEDIDA", "REABILITACAO");
    }

    @Test
    void naoReabilitaUsuarioDeOutraEmpresa() throws Exception {
        Conta deFora = operador(EMPRESA_B);
        provedor.alterarSituacao(deFora.id(), false);

        mvc.perform(chamar(POST, "/v1/users/" + deFora.id() + "/enable", gerente(EMPRESA_A).token()))
                .andExpect(status().isNotFound());
        mvc.perform(chamar(POST, "/v1/users/" + deFora.id() + "/enable", operador(EMPRESA_B).token()))
                .andExpect(status().isForbidden());
        assertThat(provedor.buscar(deFora.id()).orElseThrow().ativo()).isFalse();
    }
}
