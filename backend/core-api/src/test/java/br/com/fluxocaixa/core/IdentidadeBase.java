package br.com.fluxocaixa.core;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request;

import br.com.fluxocaixa.core.application.dto.ComandoCadastro;
import br.com.fluxocaixa.core.application.usecases.ProvedorUsuarios;
import br.com.fluxocaixa.core.domain.model.PerfilAcesso;
import com.jayway.jsonpath.JsonPath;
import com.nimbusds.jwt.SignedJWT;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.wait.strategy.Wait;
import org.testcontainers.images.builder.Transferable;

/** Keycloak real, com o realm do projeto. As garantias daqui valem para qualquer outro provedor (U2). */
public abstract class IdentidadeBase extends IntegracaoBase {

    protected static final String SENHA_PROVISORIA = "Provisoria2345xyz";

    private static final long MEMORIA = 900L * 1024 * 1024;
    private static final GenericContainer<?> KEYCLOAK = new GenericContainer<>("quay.io/keycloak/keycloak:26.8.4")
            .withCommand("start-dev", "--import-realm")
            .withEnv("IDP_GESTAO_SEGREDO", "segredo-de-teste")
            // Endereço público fixo, diferente do usado pela core-api, como em todos os ambientes.
            .withEnv("KC_HOSTNAME", "https://localhost:9443")
            .withCopyToContainer(Transferable.of(realm()), "/opt/keycloak/data/import/realm.json")
            .withCreateContainerCmdModifier(c -> c.getHostConfig().withMemory(MEMORIA))
            .withExposedPorts(8080)
            .waitingFor(Wait.forHttp("/realms/fluxo-caixa"));

    static {
        KEYCLOAK.start();
    }

    @MockitoSpyBean
    protected ProvedorUsuarios provedor;

    @DynamicPropertySource
    static void identidade(DynamicPropertyRegistry p) {
        p.add("app.identidade.admin-url", () -> endereco() + "/admin/realms/fluxo-caixa");
        p.add("app.identidade.segredo", () -> "segredo-de-teste");
    }

    /** O realm versionado; só o TLS obrigatório é retirado, porque o contêiner de teste usa HTTP. */
    private static String realm() {
        try {
            Path arquivo = Path.of(System.getProperty("raiz.projeto"), "infra/keycloak/realm-fluxo-caixa.json");
            return Files.readString(arquivo).replace("\"sslRequired\": \"all\"", "\"sslRequired\": \"none\"");
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static String endereco() {
        return "http://" + KEYCLOAK.getHost() + ":" + KEYCLOAK.getMappedPort(8080);
    }

    /** Usuário existente no provedor, com um token da core-api para o mesmo {@code sub}. */
    public record Conta(UUID id, String usuario, UUID empresa, PerfilAcesso perfil) {

        public String token() {
            return assinar(CHAVE, c -> c.subject(id.toString()).claim("preferred_username", usuario)
                    .claim("empresa_id", empresa.toString()).claim("roles", List.of(perfil.name())));
        }
    }

    protected Conta gerente(UUID empresa) {
        return conta(empresa, PerfilAcesso.GERENTE);
    }

    protected Conta operador(UUID empresa) {
        return conta(empresa, PerfilAcesso.OPERADOR);
    }

    private Conta conta(UUID empresa, PerfilAcesso perfil) {
        String usuario = nomeLivre();
        UUID id = provedor.criar(empresa,
                new ComandoCadastro("Maria Teste", usuario, usuario + "@teste.local", perfil), SENHA_PROVISORIA);
        return new Conta(id, usuario, empresa, perfil);
    }

    protected static String nomeLivre() {
        return "t-" + UUID.randomUUID().toString().substring(0, 18);
    }

    /** Empresa própria do teste, para controlar quantos Gerentes ela tem. */
    protected static UUID novaEmpresa() {
        UUID id = UUID.randomUUID();
        String documento = "%014d".formatted(Math.floorMod(id.getMostSignificantBits(), 100_000_000_000_000L));
        banco().sql("INSERT INTO empresa (id, razao_social, documento) VALUES (?, 'Empresa de teste', ?)")
                .params(id, documento).update();
        return id;
    }

    protected static MockHttpServletRequestBuilder chamar(HttpMethod metodo, String rota, String token) {
        return request(metodo, rota).header("Authorization", "Bearer " + token).contentType(MediaType.APPLICATION_JSON);
    }

    protected static List<String> auditoria(UUID usuarioId) {
        return banco().sql("SELECT acao FROM log_auditoria WHERE entidade_id = ? ORDER BY executado_em")
                .param(usuarioId).query(String.class).list();
    }

    protected static String situacaoDaSenha(UUID usuarioId) {
        return banco().sql("SELECT situacao FROM senha_provisoria WHERE usuario_id = ? ORDER BY gerada_em DESC LIMIT 1")
                .param(usuarioId).query(String.class).single();
    }

    // --- O provedor visto pelo usuário ---

    protected static HttpResponse<String> entrar(String usuario, String senha) {
        return pedirToken(Map.of("grant_type", "password", "username", usuario, "password", senha));
    }

    protected static HttpResponse<String> renovar(HttpResponse<String> sessao) {
        String renovacao = JsonPath.read(sessao.body(), "$.refresh_token");
        return pedirToken(Map.of("grant_type", "refresh_token", "refresh_token", renovacao));
    }

    protected static Map<String, Object> claims(HttpResponse<String> sessao) {
        assertThat(sessao.statusCode()).as(sessao.body()).isEqualTo(200);
        try {
            String token = JsonPath.read(sessao.body(), "$.access_token");
            return SignedJWT.parse(token).getJWTClaimsSet().getClaims();
        } catch (java.text.ParseException e) {
            throw new IllegalStateException(e);
        }
    }

    /** O que a tela de troca obrigatória faz no primeiro acesso. */
    protected static void criarSenhaPropria(UUID id, String senha) {
        HttpResponse<String> r = enviar(HttpRequest.newBuilder(
                        URI.create(endereco() + "/admin/realms/fluxo-caixa/users/" + id + "/reset-password"))
                .header("Authorization", "Bearer " + tokenDeServico()).header("Content-Type", "application/json")
                .PUT(HttpRequest.BodyPublishers.ofString(
                        "{\"type\":\"password\",\"temporary\":false,\"value\":\"" + senha + "\"}")).build());
        assertThat(r.statusCode()).as(r.body()).isEqualTo(204);
    }

    protected static String tokenDeServico() {
        HttpResponse<String> r = formulario(Map.of("grant_type", "client_credentials",
                "client_id", "fluxo-caixa-gestao", "client_secret", "segredo-de-teste"));
        return JsonPath.read(r.body(), "$.access_token");
    }

    protected static int statusAdministrativo(String caminho) {
        return enviar(HttpRequest.newBuilder(URI.create(endereco() + "/admin/realms" + caminho))
                .header("Authorization", "Bearer " + tokenDeServico()).build()).statusCode();
    }

    protected static HttpResponse<String> pedirToken(Map<String, String> campos) {
        Map<String, String> todos = new java.util.HashMap<>(campos);
        todos.put("client_id", "postman");
        return formulario(todos);
    }

    private static HttpResponse<String> formulario(Map<String, String> campos) {
        String corpo = campos.entrySet().stream()
                .map(c -> c.getKey() + "=" + URLEncoder.encode(c.getValue(), StandardCharsets.UTF_8))
                .collect(Collectors.joining("&"));
        return enviar(HttpRequest.newBuilder(
                        URI.create(endereco() + "/realms/fluxo-caixa/protocol/openid-connect/token"))
                .header("Content-Type", "application/x-www-form-urlencoded")
                .POST(HttpRequest.BodyPublishers.ofString(corpo)).build());
    }

    private static HttpResponse<String> enviar(HttpRequest pedido) {
        try (HttpClient cliente = HttpClient.newHttpClient()) {
            return cliente.send(pedido, HttpResponse.BodyHandlers.ofString());
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(e);
        }
    }
}
