package br.com.fluxocaixa.core;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jose.jwk.gen.RSAKeyGenerator;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Date;
import java.util.List;
import java.util.UUID;
import java.util.function.Consumer;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.MountableFile;

/** PostgreSQL real, com os usuários de infra/, e um provedor de chaves local. Compartilhado entre as classes. */
@SpringBootTest
@AutoConfigureMockMvc
public abstract class IntegracaoBase {

    protected static final UUID EMPRESA_A = UUID.fromString("11111111-1111-4111-8111-111111111111");
    protected static final UUID EMPRESA_B = UUID.fromString("22222222-2222-4222-8222-222222222222");
    protected static final UUID CATEGORIA_A = UUID.fromString("c1000000-0000-4000-8000-000000000001");
    protected static final UUID CATEGORIA_INATIVA = UUID.fromString("c1000000-0000-4000-8000-000000000009");
    protected static final UUID CATEGORIA_B = UUID.fromString("c2000000-0000-4000-8000-000000000001");
    protected static final UUID PIX = UUID.fromString("a0000000-0000-4000-8000-000000000002");
    protected static final ZoneId FUSO = ZoneId.of("America/Sao_Paulo");
    protected static final String AUDIENCIA = "fluxo-caixa-api";
    protected static final RSAKey CHAVE = gerarChave("teste");
    protected static final String EMISSOR;

    private static final String SENHA = "teste";
    private static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer("postgres:17")
            .withEnv("CORE_MIGRACAO_PASSWORD", SENHA)
            .withEnv("CORE_API_DB_PASSWORD", SENHA)
            .withEnv("OUTBOX_RELAY_DB_PASSWORD", SENHA)
            .withCopyFileToContainer(
                    MountableFile.forHostPath(
                            Path.of(System.getProperty("raiz.projeto"), "infra/postgres/init-usuarios.sh"), 0755),
                    "/docker-entrypoint-initdb.d/init-usuarios.sh");

    static {
        POSTGRES.start();
        try {
            HttpServer idp = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
            byte[] jwks = new JWKSet(CHAVE.toPublicJWK()).toString().getBytes(StandardCharsets.UTF_8);
            idp.createContext("/jwks", troca -> {
                troca.getResponseHeaders().add("Content-Type", "application/json");
                troca.sendResponseHeaders(200, jwks.length);
                troca.getResponseBody().write(jwks);
                troca.close();
            });
            idp.start();
            EMISSOR = "http://127.0.0.1:" + idp.getAddress().getPort();
        } catch (IOException e) {
            throw new ExceptionInInitializerError(e);
        }
    }

    @Autowired
    protected MockMvc mvc;

    @MockitoSpyBean
    protected Clock relogio;

    @DynamicPropertySource
    static void propriedades(DynamicPropertyRegistry p) {
        p.add("CORE_API_DB_URL", IntegracaoBase::url);
        p.add("CORE_API_DB_PASSWORD", () -> SENHA);
        p.add("CORE_MIGRACAO_PASSWORD", () -> SENHA);
        p.add("spring.flyway.locations", () -> "classpath:db/migration,classpath:db/dev");
        p.add("app.seguranca.emissor", () -> EMISSOR);
        p.add("app.seguranca.jwks-uri", () -> EMISSOR + "/jwks");
        p.add("app.seguranca.ssl-bundle", () -> "");
        p.add("app.identidade.agendamento", () -> "false"); // os testes chamam a rotina diretamente
        // O MockMvc não abre porta; o TLS real é verificado em execução.
        p.add("TLS_CERTIFICADO", () -> "");
        p.add("TLS_CHAVE", () -> "");
        p.add("TLS_CA", () -> "");
    }

    private static String url() {
        return "jdbc:postgresql://%s:%d/fluxo_caixa".formatted(POSTGRES.getHost(), POSTGRES.getMappedPort(5432));
    }

    protected static Connection conexao(String usuario) throws SQLException {
        return DriverManager.getConnection(url(), usuario, SENHA);
    }

    /** Dono do esquema: enxerga tabelas que a core-api não pode ler, como a auditoria. */
    protected static JdbcClient banco() {
        return JdbcClient.create(new DriverManagerDataSource(url(), "core_migracao", SENHA));
    }

    protected static LocalDate hoje() {
        return LocalDate.now(FUSO);
    }

    protected static String operadorA() {
        return token("operador.a", EMPRESA_A, "OPERADOR");
    }

    protected static String token(String usuario, UUID empresa, String... perfis) {
        return assinar(CHAVE, claims -> claims
                .claim("preferred_username", usuario)
                .claim("empresa_id", empresa.toString())
                .claim("roles", List.of(perfis)));
    }

    /** Token válido da empresa A como base; {@code ajuste} altera o que o teste precisa. */
    protected static String assinar(RSAKey chave, Consumer<JWTClaimsSet.Builder> ajuste) {
        JWTClaimsSet.Builder claims = new JWTClaimsSet.Builder()
                .issuer(EMISSOR).audience(AUDIENCIA).subject("sub")
                .issueTime(new Date()).expirationTime(Date.from(Instant.now().plusSeconds(600)))
                .claim("preferred_username", "operador.a")
                .claim("empresa_id", EMPRESA_A.toString())
                .claim("roles", List.of("OPERADOR"));
        ajuste.accept(claims);
        try {
            SignedJWT jwt = new SignedJWT(
                    new JWSHeader.Builder(JWSAlgorithm.RS256).keyID(chave.getKeyID()).build(), claims.build());
            jwt.sign(new RSASSASigner(chave));
            return jwt.serialize();
        } catch (JOSEException e) {
            throw new IllegalStateException(e);
        }
    }

    protected static RSAKey gerarChave(String kid) {
        try {
            return new RSAKeyGenerator(2048).keyID(kid).generate();
        } catch (JOSEException e) {
            throw new IllegalStateException(e);
        }
    }

    protected static String corpo(String valor, UUID categoria) {
        return corpo(valor, categoria, hoje());
    }

    protected static String corpo(String valor, UUID categoria, LocalDate data) {
        return """
                {"type":"ENTRADA","amount":"%s","transaction_date":"%s","category_id":"%s",
                 "payment_method_id":"%s","description":"Venda de teste"}""".formatted(valor, data, categoria, PIX);
    }

    protected static MockHttpServletRequestBuilder registrar(String token, String chave, String corpo) {
        return post("/v1/transactions")
                .header("Authorization", "Bearer " + token)
                .header("Idempotency-Key", chave)
                .contentType(MediaType.APPLICATION_JSON)
                .content(corpo);
    }

    protected static String novaChave() {
        return UUID.randomUUID().toString();
    }
}
