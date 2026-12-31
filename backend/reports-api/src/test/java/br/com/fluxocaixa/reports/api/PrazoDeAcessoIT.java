package br.com.fluxocaixa.reports.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

import br.com.fluxocaixa.reports.IntegracaoBase;
import com.jayway.jsonpath.JsonPath;
import java.nio.file.Path;
import java.time.Instant;
import java.util.Date;
import org.junit.jupiter.api.Test;

/** Usuário desabilitado perde o acesso em até 5 minutos: validade do token mais a tolerância de relógio (U4). */
class PrazoDeAcessoIT extends IntegracaoBase {

    @Test
    void tokenEmitidoHa5MinutosERecusado() throws Exception {
        int validade = JsonPath.<Integer>read(
                Path.of(System.getProperty("raiz.projeto"), "infra/keycloak/realm-fluxo-caixa.json").toFile(),
                "$.accessTokenLifespan");

        assertThat(status(validade, 290)).isNotEqualTo(401); // a tolerância existe e entra na conta
        assertThat(status(validade, 300)).isEqualTo(401);
    }

    private int status(int validade, int idade) throws Exception {
        Instant emissao = Instant.now().minusSeconds(idade);
        String token = assinar(CHAVE, c -> c
                .issueTime(Date.from(emissao)).expirationTime(Date.from(emissao.plusSeconds(validade))));
        return mvc.perform(get("/v1/reports/daily-balance").header("Authorization", "Bearer " + token))
                .andReturn().getResponse().getStatus();
    }
}
