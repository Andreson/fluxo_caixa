package br.com.fluxocaixa.reports;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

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
import java.io.UncheckedIOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.ZoneId;
import java.util.Date;
import java.util.List;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.stream.Stream;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.SimpleMongoClientDatabaseFactory;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.utility.DockerImageName;

/** MongoDB e Redis reais, com os usuários de infra/, e um provedor de chaves local. Compartilhado entre as classes. */
@SpringBootTest
@AutoConfigureMockMvc
public abstract class IntegracaoBase {

    protected static final UUID EMPRESA_A = UUID.fromString("11111111-1111-4111-8111-111111111111");
    protected static final UUID EMPRESA_B = UUID.fromString("22222222-2222-4222-8222-222222222222");
    protected static final ZoneId FUSO = ZoneId.of("America/Sao_Paulo");
    protected static final String AUDIENCIA = "fluxo-caixa-api";
    protected static final RSAKey CHAVE = gerarChave("teste");
    protected static final String EMISSOR;

    protected static final GenericContainer<?> REDIS = new GenericContainer<>("redis:8-alpine")
            .withExposedPorts(6379).withCommand("redis-server", "--requirepass", "teste", "--save", "");

    protected static final GenericContainer<?> MINIO = new GenericContainer<>(imagemMinio())
            .withExposedPorts(9000).withCommand("server", "/data")
            .withEnv("MINIO_ROOT_USER", "minio").withEnv("MINIO_ROOT_PASSWORD", "teste-minio");

    static {
        REDIS.start();
        MINIO.start();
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

    /** Grava como o consumer-consolidation-data; a reports-api só pode ler as projeções. */
    protected static final MongoTemplate PROJECOES =
            new MongoTemplate(new SimpleMongoClientDatabaseFactory(MongoDeTeste.uri("consolidation")));

    @DynamicPropertySource
    static void propriedades(DynamicPropertyRegistry p) {
        p.add("REPORTS_MONGO_URI", () -> MongoDeTeste.uri("reports"));
        p.add("REDIS_HOST", REDIS::getHost);
        p.add("spring.data.redis.port", () -> REDIS.getMappedPort(6379));
        p.add("REDIS_PASSWORD", () -> "teste");
        p.add("S3_ENDPOINT", () -> "http://" + MINIO.getHost() + ":" + MINIO.getMappedPort(9000));
        p.add("S3_ENDPOINT_PUBLICO", () -> "http://" + MINIO.getHost() + ":" + MINIO.getMappedPort(9000));
        p.add("S3_BUCKET", () -> "teste");
        p.add("app.armazenamento.usuario", () -> "minio");
        p.add("app.armazenamento.senha", () -> "teste-minio");
        p.add("app.armazenamento.criar-bucket", () -> true);
        p.add("app.armazenamento.tempo-limite", () -> "1s");
        p.add("app.exportacao.agendamento", () -> false);
        p.add("app.seguranca.emissor", () -> EMISSOR);
        p.add("app.seguranca.jwks-uri", () -> EMISSOR + "/jwks");
        p.add("app.seguranca.ssl-bundle", () -> "");
        // O MockMvc não abre porta; o TLS real é verificado em execução.
        p.add("TLS_CERTIFICADO", () -> "");
        p.add("TLS_CHAVE", () -> "");
        p.add("TLS_CA", () -> "");
    }

    protected static String gerente(UUID empresa) {
        return token("gerente", empresa, "GERENTE");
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
                .claim("preferred_username", "gerente.a")
                .claim("empresa_id", EMPRESA_A.toString())
                .claim("roles", List.of("GERENTE"));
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

    protected static MockHttpServletRequestBuilder saldo(String token, String inicio, String fim) {
        return get("/v1/reports/daily-balance").param("start_date", inicio).param("end_date", fim)
                .header("Authorization", "Bearer " + token);
    }

    /** A mesma imagem, fixada por digest, do ambiente local. */
    private static DockerImageName imagemMinio() {
        try (Stream<String> linhas = Files.lines(
                Path.of(System.getProperty("raiz.projeto"), "infra/docker-compose.yml"))) {
            return DockerImageName.parse(linhas.map(String::trim).filter(l -> l.startsWith("image: cgr.dev"))
                    .findFirst().orElseThrow().substring("image: ".length()));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    protected static void pausar(GenericContainer<?> container) {
        container.getDockerClient().pauseContainerCmd(container.getContainerId()).exec();
    }

    protected static void retomar(GenericContainer<?> container) {
        container.getDockerClient().unpauseContainerCmd(container.getContainerId()).exec();
    }
}
