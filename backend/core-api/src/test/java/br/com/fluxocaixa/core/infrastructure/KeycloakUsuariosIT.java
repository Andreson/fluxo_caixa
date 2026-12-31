package br.com.fluxocaixa.core.infrastructure;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import br.com.fluxocaixa.core.IdentidadeBase;
import br.com.fluxocaixa.core.application.dto.ComandoCadastro;
import br.com.fluxocaixa.core.application.dto.Usuario;
import br.com.fluxocaixa.core.application.exceptions.UsuarioDuplicadoException;
import br.com.fluxocaixa.core.domain.model.PerfilAcesso;
import java.net.http.HttpResponse;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;

/** Hipóteses sobre o provedor em que a gestão de usuários se apoia. */
class KeycloakUsuariosIT extends IdentidadeBase {

    @ParameterizedTest
    @EnumSource(PerfilAcesso.class)
    void criaComPerfilEmpresaESenhaEmUmaChamada(PerfilAcesso perfil) {
        String nome = nomeLivre();
        UUID id = provedor.criar(EMPRESA_B, new ComandoCadastro("José D'Ávila", nome, nome + "@teste.local", perfil),
                SENHA_PROVISORIA);

        assertThat(provedor.buscar(id)).contains(new Usuario(
                id, EMPRESA_B, "José D'Ávila", nome, nome + "@teste.local", perfil, true, true));
        assertThat(entrar(nome, SENHA_PROVISORIA).body()).contains("Account is not fully set up");

        criarSenhaPropria(id, "MinhaSenha2345");
        Map<String, Object> claims = claims(entrar(nome, "MinhaSenha2345"));
        // O provedor acrescenta papéis próprios, que as APIs ignoram; dos perfis, só o escolhido.
        assertThat((List<?>) claims.get("roles")).filteredOn(r -> r.equals("OPERADOR") || r.equals("GERENTE"))
                .isEqualTo(List.of(perfil.name()));
        assertThat(claims)
                .containsEntry("empresa_id", EMPRESA_B.toString())
                .containsEntry("sub", id.toString());
        assertThat(provedor.buscar(id).orElseThrow().trocaPendente()).isFalse();
    }

    /** Uma sessão offline continuaria valendo depois de o Gerente encerrar as sessões. */
    @Test
    void naoConcedeSessaoOffline() {
        Conta conta = operador(EMPRESA_A);
        criarSenhaPropria(conta.id(), "MinhaSenha2345");

        HttpResponse<String> r = pedirToken(Map.of("grant_type", "password", "username", conta.usuario(),
                "password", "MinhaSenha2345", "scope", "openid offline_access"));

        assertThat(r.statusCode()).isEqualTo(400);
        assertThat(r.body()).contains("invalid_scope");
    }

    @Test
    void usuariosDoRealmContinuamComOsMesmosDadosNoToken() {
        assertThat(claims(entrar("gerente.a", "gerente.a-dev")))
                .containsEntry("roles", List.of("GERENTE"))
                .containsEntry("empresa_id", EMPRESA_A.toString())
                .containsEntry("aud", List.of(AUDIENCIA));
        assertThat(claims(entrar("operador.b", "operador.b-dev"))).containsEntry("roles", List.of("OPERADOR"));
    }

    @Test
    void desabilitarPreservaOsDadosERecusaLoginERenovacao() {
        Conta conta = operador(EMPRESA_A);
        criarSenhaPropria(conta.id(), "MinhaSenha2345");
        HttpResponse<String> sessao = entrar(conta.usuario(), "MinhaSenha2345");
        Usuario antes = provedor.buscar(conta.id()).orElseThrow();

        provedor.alterarSituacao(conta.id(), false);

        assertThat(provedor.buscar(conta.id())).contains(antes.comAtivo(false));
        assertThat(renovar(sessao).statusCode()).isEqualTo(400);
        assertThat(entrar(conta.usuario(), "MinhaSenha2345").statusCode()).isEqualTo(400);

        provedor.alterarSituacao(conta.id(), true);
        assertThat(provedor.buscar(conta.id())).contains(antes);
        assertThat(entrar(conta.usuario(), "MinhaSenha2345").statusCode()).isEqualTo(200);
    }

    @Test
    void encerrarSessoesRecusaARenovacao() {
        Conta conta = operador(EMPRESA_A);
        criarSenhaPropria(conta.id(), "MinhaSenha2345");
        HttpResponse<String> sessao = entrar(conta.usuario(), "MinhaSenha2345");

        provedor.encerrarSessoes(conta.id());

        assertThat(renovar(sessao).statusCode()).isEqualTo(400);
    }

    @Test
    void listaSoAEmpresaComOPerfilDeCadaUm() {
        UUID empresa = novaEmpresa();
        Conta gerente = gerente(empresa);
        Conta operador = operador(empresa);
        provedor.alterarSituacao(operador.id(), false);

        assertThat(provedor.listar(empresa, null, 0, 10)).extracting(Usuario::id, Usuario::perfil)
                .containsExactlyInAnyOrder(
                        org.assertj.core.groups.Tuple.tuple(gerente.id(), PerfilAcesso.GERENTE),
                        org.assertj.core.groups.Tuple.tuple(operador.id(), PerfilAcesso.OPERADOR));
        assertThat(provedor.listar(empresa, true, 0, 10)).extracting(Usuario::id).containsExactly(gerente.id());
        assertThat(provedor.listar(empresa, false, 0, 10)).extracting(Usuario::id).containsExactly(operador.id());
    }

    @Test
    void informaQualCampoEstaDuplicado() {
        Conta existente = operador(EMPRESA_A);
        ComandoCadastro mesmoNome = new ComandoCadastro(
                "Outra", existente.usuario(), nomeLivre() + "@teste.local", PerfilAcesso.OPERADOR);
        ComandoCadastro mesmoEmail = new ComandoCadastro(
                "Outra", nomeLivre(), existente.usuario() + "@teste.local", PerfilAcesso.OPERADOR);

        assertThatThrownBy(() -> provedor.criar(EMPRESA_B, mesmoNome, SENHA_PROVISORIA))
                .isInstanceOfSatisfying(UsuarioDuplicadoException.class, e -> assertThat(e.campo()).isEqualTo("username"));
        assertThatThrownBy(() -> provedor.criar(EMPRESA_B, mesmoEmail, SENHA_PROVISORIA))
                .isInstanceOfSatisfying(UsuarioDuplicadoException.class, e -> assertThat(e.campo()).isEqualTo("email"));
    }

    @Test
    void inexistenteEContaDeServicoNaoSaoUsuarios() {
        assertThat(provedor.buscar(UUID.randomUUID())).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(strings = {"/fluxo-caixa/clients", "/fluxo-caixa/events", "/master/users", "/fluxo-caixa/roles"})
    void aCredencialSoGerenciaUsuariosDoProprioRealm(String caminho) {
        assertThat(statusAdministrativo(caminho)).isEqualTo(403);
    }
}
