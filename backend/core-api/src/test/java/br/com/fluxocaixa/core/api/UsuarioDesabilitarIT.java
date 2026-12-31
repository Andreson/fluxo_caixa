package br.com.fluxocaixa.core.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.doThrow;
import static org.springframework.http.HttpMethod.POST;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import br.com.fluxocaixa.core.IdentidadeBase;
import br.com.fluxocaixa.core.application.exceptions.ProvedorIndisponivelException;
import java.net.http.HttpResponse;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class UsuarioDesabilitarIT extends IdentidadeBase {

    private static String rota(UUID id) {
        return "/v1/users/" + id + "/disable";
    }

    @Test
    void desabilitaEncerraAsSessoesEPodeSerRepetida() throws Exception {
        Conta autor = gerente(EMPRESA_A);
        Conta alvo = operador(EMPRESA_A);
        criarSenhaPropria(alvo.id(), "MinhaSenha2345");
        HttpResponse<String> sessao = entrar(alvo.usuario(), "MinhaSenha2345");

        for (int i = 0; i < 2; i++) {
            mvc.perform(chamar(POST, rota(alvo.id()), autor.token()))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.status").value("DESABILITADO"));
        }

        assertThat(renovar(sessao).statusCode()).isEqualTo(400);
        assertThat(entrar(alvo.usuario(), "MinhaSenha2345").statusCode()).isEqualTo(400);
        assertThat(auditoria(alvo.id())).containsExactly("DESABILITACAO_PEDIDA", "DESABILITACAO");
    }

    @Test
    void outraEmpresaEInexistenteRespondemIgual() throws Exception {
        String token = gerente(EMPRESA_A).token();
        Conta deFora = operador(EMPRESA_B);
        for (UUID id : List.of(deFora.id(), UUID.randomUUID())) {
            mvc.perform(chamar(POST, rota(id), token))
                    .andExpect(status().isNotFound())
                    .andExpect(jsonPath("$.detail").value("Usuário não encontrado."));
        }
        assertThat(provedor.buscar(deFora.id()).orElseThrow().ativo()).isTrue();
    }

    @Test
    void naoDesabilitaASiMesmoEOperadorNaoDesabilitaNinguem() throws Exception {
        Conta autor = gerente(EMPRESA_A);
        mvc.perform(chamar(POST, rota(autor.id()), autor.token()))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.type").value("urn:fluxo-caixa:problema:proprio-usuario"));
        mvc.perform(chamar(POST, rota(autor.id()), operador(EMPRESA_A).token())).andExpect(status().isForbidden());
        assertThat(provedor.buscar(autor.id()).orElseThrow().ativo()).isTrue();
    }

    @Test
    void falhaDoProvedorDeixaOPedidoNaAuditoria() throws Exception {
        Conta autor = gerente(EMPRESA_A);
        Conta alvo = operador(EMPRESA_A);
        doThrow(new ProvedorIndisponivelException()).when(provedor).alterarSituacao(alvo.id(), false);

        mvc.perform(chamar(POST, rota(alvo.id()), autor.token())).andExpect(status().isServiceUnavailable());

        assertThat(auditoria(alvo.id())).containsExactly("DESABILITACAO_PEDIDA");
    }
}
