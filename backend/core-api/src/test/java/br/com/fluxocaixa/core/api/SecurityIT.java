package br.com.fluxocaixa.core.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import br.com.fluxocaixa.core.IntegracaoBase;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.MACSigner;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.PlainJWT;
import com.nimbusds.jwt.SignedJWT;
import java.time.Instant;
import java.util.Date;
import java.util.List;
import java.util.UUID;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.http.MediaType;

class SecurityIT extends IntegracaoBase {

    static Stream<Arguments> tokensInvalidos() throws Exception {
        String valido = operadorA();
        String[] partes = valido.split("\\.");
        String outroPayload = token("gerente.a", EMPRESA_B, "GERENTE").split("\\.")[1];
        JWTClaimsSet claims = SignedJWT.parse(valido).getJWTClaimsSet();

        SignedJWT hs256 = new SignedJWT(new JWSHeader(JWSAlgorithm.HS256), claims);
        hs256.sign(new MACSigner(CHAVE.toRSAPublicKey().getEncoded()));
        SignedJWT rs512 = new SignedJWT(
                new JWSHeader.Builder(JWSAlgorithm.RS512).keyID(CHAVE.getKeyID()).build(), claims);
        rs512.sign(new RSASSASigner(CHAVE));

        return Stream.of(
                Arguments.of("payload adulterado", partes[0] + "." + outroPayload + "." + partes[2]),
                Arguments.of("alg none", new PlainJWT(claims).serialize()),
                Arguments.of("HS256 com a chave pública", hs256.serialize()),
                Arguments.of("RS512", rs512.serialize()),
                Arguments.of("outra chave", assinar(gerarChave(CHAVE.getKeyID()), c -> {})),
                Arguments.of("expirado", assinar(CHAVE,
                        c -> c.expirationTime(Date.from(Instant.now().minusSeconds(120))))),
                Arguments.of("sem validade", assinar(CHAVE, c -> c.expirationTime(null))),
                Arguments.of("outra audiência", assinar(CHAVE, c -> c.audience("outra-api"))),
                Arguments.of("outro emissor", assinar(CHAVE, c -> c.issuer("https://outro.exemplo"))),
                Arguments.of("sem empresa", assinar(CHAVE, c -> c.claim("empresa_id", null))),
                Arguments.of("empresa malformada", assinar(CHAVE, c -> c.claim("empresa_id", "1"))),
                Arguments.of("texto qualquer", "abc"));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("tokensInvalidos")
    void recusaTokenInvalido(String caso, String token) throws Exception {
        mvc.perform(get("/v1/transactions").header("Authorization", "Bearer " + token))
                .andExpect(status().isUnauthorized())
                .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(header().string("WWW-Authenticate", "Bearer"))
                .andExpect(jsonPath("$.type").value("urn:fluxo-caixa:problema:nao-autenticado"));
    }

    @Test
    void recusaRequisicaoSemToken() throws Exception {
        for (String rota : List.of("/v1/transactions", "/v1/categories", "/v1/payment-methods", "/inexistente")) {
            mvc.perform(get(rota)).andExpect(status().isUnauthorized());
        }
    }

    @Test
    void perfilDesconhecidoRecebe403EFicaNaAuditoria() throws Exception {
        String usuario = "sem-perfil-" + UUID.randomUUID();

        mvc.perform(get("/v1/transactions").header("Authorization", "Bearer " + token(usuario, EMPRESA_A, "OUTRO")))
                .andExpect(status().isForbidden())
                .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON));

        assertThat(banco().sql("SELECT acao FROM log_auditoria WHERE executado_por = ?")
                .param(usuario).query(String.class).list()).containsExactly("ACESSO_NEGADO");
    }

    @Test
    void empresaInexistenteRecebe403() throws Exception {
        String token = token("alguem", UUID.randomUUID(), "GERENTE");

        mvc.perform(registrar(token, novaChave(), corpo("10.00", CATEGORIA_A))).andExpect(status().isForbidden());
    }

    @Test
    void propagaCorrelacaoValidaESubstituiAInvalida() throws Exception {
        mvc.perform(get("/v1/payment-methods").header("Authorization", "Bearer " + operadorA())
                        .header("X-Correlation-Id", "pedido-42"))
                .andExpect(status().isOk())
                .andExpect(header().string("X-Correlation-Id", "pedido-42"))
                .andExpect(header().string("Cache-Control", "no-store"));

        String gerado = mvc.perform(get("/v1/payment-methods").header("X-Correlation-Id", "a b;c"))
                .andExpect(header().string("Cache-Control", "no-store"))
                .andReturn().getResponse().getHeader("X-Correlation-Id");
        assertThat(UUID.fromString(gerado)).isNotNull();
    }
}
