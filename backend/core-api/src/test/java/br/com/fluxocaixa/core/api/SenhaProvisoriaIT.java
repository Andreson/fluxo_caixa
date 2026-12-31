package br.com.fluxocaixa.core.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.doThrow;
import static org.springframework.http.HttpMethod.POST;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import br.com.fluxocaixa.core.IdentidadeBase;
import br.com.fluxocaixa.core.application.exceptions.ProvedorIndisponivelException;
import com.jayway.jsonpath.JsonPath;
import java.net.http.HttpResponse;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class SenhaProvisoriaIT extends IdentidadeBase {

    private static String rota(UUID id) {
        return "/v1/users/" + id + "/temporary-password";
    }

    @Test
    void substituiASenhaEEncerraAsSessoes() throws Exception {
        Conta autor = gerente(EMPRESA_A);
        Conta alvo = operador(EMPRESA_A);
        criarSenhaPropria(alvo.id(), "MinhaSenha2345");
        HttpResponse<String> sessao = entrar(alvo.usuario(), "MinhaSenha2345");

        String primeira = gerar(autor, alvo);
        String segunda = gerar(autor, alvo);

        assertThat(segunda).isNotEqualTo(primeira);
        assertThat(renovar(sessao).statusCode()).isEqualTo(400);
        // Antes das recusas: duas seguidas fazem o provedor bloquear o usuário por um minuto.
        assertThat(entrar(alvo.usuario(), segunda).body()).contains("Account is not fully set up");
        assertThat(entrar(alvo.usuario(), "MinhaSenha2345").body()).contains("Invalid user credentials");
        assertThat(entrar(alvo.usuario(), primeira).body()).contains("Invalid user credentials");
        assertThat(banco().sql("SELECT situacao FROM senha_provisoria WHERE usuario_id = ? ORDER BY gerada_em")
                .param(alvo.id()).query(String.class).list()).containsExactly("SUBSTITUIDA", "PENDENTE");
        assertThat(auditoria(alvo.id()))
                .containsExactly("SENHA_PEDIDA", "SENHA_GERADA", "SENHA_PEDIDA", "SENHA_GERADA");
    }

    @Test
    void recusaDesabilitadoProprioUsuarioOutraEmpresaEOperador() throws Exception {
        Conta autor = gerente(EMPRESA_A);
        Conta desabilitado = operador(EMPRESA_A);
        provedor.alterarSituacao(desabilitado.id(), false);

        mvc.perform(chamar(POST, rota(desabilitado.id()), autor.token()))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.type").value("urn:fluxo-caixa:problema:usuario-desabilitado"));
        mvc.perform(chamar(POST, rota(autor.id()), autor.token()))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.type").value("urn:fluxo-caixa:problema:proprio-usuario"));
        mvc.perform(chamar(POST, rota(operador(EMPRESA_B).id()), autor.token())).andExpect(status().isNotFound());
        mvc.perform(chamar(POST, rota(autor.id()), operador(EMPRESA_A).token())).andExpect(status().isForbidden());
    }

    @Test
    void naoDevolveASenhaSeAsSessoesNaoForemEncerradas() throws Exception {
        Conta autor = gerente(EMPRESA_A);
        Conta alvo = operador(EMPRESA_A);
        doThrow(new ProvedorIndisponivelException()).when(provedor).encerrarSessoes(alvo.id());

        String corpo = mvc.perform(chamar(POST, rota(alvo.id()), autor.token()))
                .andExpect(status().isServiceUnavailable()).andReturn().getResponse().getContentAsString();

        assertThat(corpo).doesNotContain("temporary_password");
        assertThat(auditoria(alvo.id())).containsExactly("SENHA_PEDIDA");
    }

    private String gerar(Conta autor, Conta alvo) throws Exception {
        return JsonPath.read(mvc.perform(chamar(POST, rota(alvo.id()), autor.token()))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.expires_at").exists())
                .andReturn().getResponse().getContentAsString(), "$.temporary_password");
    }
}
