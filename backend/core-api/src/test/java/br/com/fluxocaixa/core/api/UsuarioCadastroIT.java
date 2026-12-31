package br.com.fluxocaixa.core.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.http.HttpMethod.POST;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import br.com.fluxocaixa.core.IdentidadeBase;
import br.com.fluxocaixa.core.domain.model.PerfilAcesso;
import com.jayway.jsonpath.JsonPath;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.mock.web.MockHttpServletResponse;

class UsuarioCadastroIT extends IdentidadeBase {

    private static String corpo(String nome, String usuario, String email, String perfil) {
        return "{\"name\":\"%s\",\"username\":\"%s\",\"email\":\"%s\",\"role\":\"%s\"}".formatted(nome, usuario, email, perfil);
    }

    @ParameterizedTest
    @EnumSource(PerfilAcesso.class)
    void cadastraNaEmpresaDoAutorEDevolveASenhaUmaVez(PerfilAcesso perfil) throws Exception {
        Conta autor = gerente(EMPRESA_A);
        String usuario = nomeLivre();

        MockHttpServletResponse resposta = mvc.perform(chamar(POST, "/v1/users", autor.token())
                        .content(corpo("Ana Souza", usuario, usuario + "@teste.local", perfil.name())))
                .andExpect(status().isCreated())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.user.role").value(perfil.name()))
                .andExpect(jsonPath("$.user.status").value("ATIVO"))
                .andExpect(jsonPath("$.user.password_change_pending").value(true))
                .andReturn().getResponse();

        UUID id = UUID.fromString(JsonPath.read(resposta.getContentAsString(), "$.user.id"));
        String senha = JsonPath.read(resposta.getContentAsString(), "$.temporary_password");
        assertThat(resposta.getHeader("Location")).endsWith("/v1/users/" + id);
        assertThat(entrar(usuario, senha).body()).contains("Account is not fully set up");
        assertThat(provedor.buscar(id).orElseThrow().empresaId()).isEqualTo(EMPRESA_A);

        Instant expiraEm = Instant.parse(JsonPath.<String>read(resposta.getContentAsString(), "$.expires_at"));
        assertThat(expiraEm).isBetween(Instant.now().plus(71, ChronoUnit.HOURS), Instant.now().plus(72, ChronoUnit.HOURS));
        assertThat(situacaoDaSenha(id)).isEqualTo("PENDENTE");

        assertThat(auditoria(id)).containsExactly("CADASTRO");
        List<Map<String, Object>> trilha = banco().sql("SELECT * FROM log_auditoria WHERE executado_por = ?")
                .param(autor.usuario()).query().listOfRows();
        assertThat(trilha).extracting(l -> l.get("acao")).containsExactlyInAnyOrder("CADASTRO_PEDIDO", "CADASTRO");
        assertThat(trilha.toString()).doesNotContain(usuario, "Ana Souza", senha);
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
        "A                 | valido     | a@teste.local | OPERADOR",
        "Ana <b>           | valido     | a@teste.local | OPERADOR",
        "' Ana'            | valido     | a@teste.local | OPERADOR",
        "Ana Souza         | ab         | a@teste.local | OPERADOR",
        "Ana Souza         | Maiuscula  | a@teste.local | OPERADOR",
        "Ana Souza         | com espaço | a@teste.local | OPERADOR",
        "Ana Souza         | valido     | sem-arroba    | OPERADOR",
        "Ana Souza         | valido     | a@b           | OPERADOR",
        "Ana Souza         | valido     | a@teste.local | ADMIN"
    })
    void recusaDadosInvalidos(String nome, String usuario, String email, String perfil) throws Exception {
        mvc.perform(chamar(POST, "/v1/users", gerente(EMPRESA_A).token()).content(corpo(nome, usuario, email, perfil)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.type").value("urn:fluxo-caixa:problema:requisicao-invalida"));
    }

    @Test
    void recusaEmpresaNoPedidoECampoAusente() throws Exception {
        String token = gerente(EMPRESA_A).token();
        String usuario = nomeLivre();
        String valido = corpo("Ana Souza", usuario, usuario + "@teste.local", "OPERADOR");

        mvc.perform(chamar(POST, "/v1/users", token)
                        .content(valido.replace("}", ",\"empresa_id\":\"" + EMPRESA_B + "\"}")))
                .andExpect(status().isBadRequest());
        mvc.perform(chamar(POST, "/v1/users", token).content("{\"name\":\"Ana Souza\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value(org.hamcrest.Matchers.containsString("role")));
        assertThat(entrar(usuario, "qualquer-senha").body()).contains("Invalid user credentials");
    }

    @Test
    void duplicadoInformaOCampo() throws Exception {
        Conta existente = operador(EMPRESA_B);
        String token = gerente(EMPRESA_A).token();

        mvc.perform(chamar(POST, "/v1/users", token)
                        .content(corpo("Ana Souza", existente.usuario(), nomeLivre() + "@teste.local", "OPERADOR")))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.type").value("urn:fluxo-caixa:problema:usuario-duplicado"))
                .andExpect(jsonPath("$.field").value("username"));
        mvc.perform(chamar(POST, "/v1/users", token)
                        .content(corpo("Ana Souza", nomeLivre(), existente.usuario() + "@teste.local", "OPERADOR")))
                .andExpect(jsonPath("$.field").value("email"));
    }

    @Test
    void operadorNaoCadastra() throws Exception {
        String usuario = nomeLivre();
        mvc.perform(chamar(POST, "/v1/users", operador(EMPRESA_A).token())
                        .content(corpo("Ana Souza", usuario, usuario + "@teste.local", "GERENTE")))
                .andExpect(status().isForbidden());
    }
}
