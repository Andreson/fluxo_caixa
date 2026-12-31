package br.com.fluxocaixa.core.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.http.HttpMethod.GET;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import br.com.fluxocaixa.core.IdentidadeBase;
import br.com.fluxocaixa.core.domain.model.PerfilAcesso;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class UsuariosListaIT extends IdentidadeBase {

    @Test
    void gerenteVeSoAPropriaEmpresaEmPaginasDe20() throws Exception {
        UUID empresa = novaEmpresa();
        Conta autor = gerente(empresa);
        for (int i = 0; i < 20; i++) {
            operador(empresa);
        }
        gerente(EMPRESA_B);

        mvc.perform(chamar(GET, "/v1/users", autor.token()))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.items.length()").value(20))
                .andExpect(jsonPath("$.has_next").value(true));
        mvc.perform(chamar(GET, "/v1/users?page=1", autor.token()))
                .andExpect(jsonPath("$.items.length()").value(1))
                .andExpect(jsonPath("$.has_next").value(false));
    }

    @Test
    void mostraOsDadosEFiltraPorSituacao() throws Exception {
        UUID empresa = novaEmpresa();
        Conta autor = gerente(empresa);
        Conta operador = operador(empresa);
        provedor.alterarSituacao(operador.id(), false);

        mvc.perform(chamar(GET, "/v1/users?status=DESABILITADO", autor.token()))
                .andExpect(jsonPath("$.items.length()").value(1))
                .andExpect(jsonPath("$.items[0].id").value(operador.id().toString()))
                .andExpect(jsonPath("$.items[0].name").value("Maria Teste"))
                .andExpect(jsonPath("$.items[0].username").value(operador.usuario()))
                .andExpect(jsonPath("$.items[0].email").value(operador.usuario() + "@teste.local"))
                .andExpect(jsonPath("$.items[0].role").value("OPERADOR"))
                .andExpect(jsonPath("$.items[0].status").value("DESABILITADO"))
                .andExpect(jsonPath("$.items[0].password_change_pending").value(true));
        mvc.perform(chamar(GET, "/v1/users?status=ATIVO", autor.token()))
                .andExpect(jsonPath("$.items.length()").value(1))
                .andExpect(jsonPath("$.items[0].role").value("GERENTE"));
        mvc.perform(chamar(GET, "/v1/users?status=OUTRO", autor.token())).andExpect(status().isBadRequest());
    }

    @Test
    void operadorGerenteDesabilitadoERebaixadoRecebem403() throws Exception {
        mvc.perform(chamar(GET, "/v1/users", operador(EMPRESA_A).token())).andExpect(status().isForbidden());

        // O token ainda diz GERENTE; o provedor é que decide.
        Conta desabilitado = gerente(EMPRESA_A);
        provedor.alterarSituacao(desabilitado.id(), false);
        mvc.perform(chamar(GET, "/v1/users", desabilitado.token())).andExpect(status().isForbidden());

        Conta operador = operador(EMPRESA_A);
        Conta forjado = new Conta(operador.id(), operador.usuario(), EMPRESA_A, PerfilAcesso.GERENTE);
        mvc.perform(chamar(GET, "/v1/users", forjado.token())).andExpect(status().isForbidden());
        Conta outraEmpresa = new Conta(gerente(EMPRESA_A).id(), "x", EMPRESA_B, PerfilAcesso.GERENTE);
        mvc.perform(chamar(GET, "/v1/users", outraEmpresa.token())).andExpect(status().isForbidden());

        assertThat(banco().sql("SELECT count(*) FROM log_auditoria WHERE acao = 'ACESSO_NEGADO' AND executado_por = ?")
                .param(desabilitado.usuario()).query(Long.class).single()).isEqualTo(1);
    }
}
