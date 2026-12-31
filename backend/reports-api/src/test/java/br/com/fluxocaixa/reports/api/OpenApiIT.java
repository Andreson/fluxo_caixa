package br.com.fluxocaixa.reports.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import br.com.fluxocaixa.reports.IntegracaoBase;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;

/** Com -Popenapi, grava o swagger.yaml versionado; sem o perfil, verifica se ele está em dia. */
class OpenApiIT extends IntegracaoBase {

    @Test
    void swaggerVersionadoCorrespondeAApi() throws Exception {
        String atual = mvc.perform(get("/v3/api-docs.yaml")).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        String saida = System.getProperty("openapi.saida");
        if (saida != null) {
            Files.createDirectories(Path.of(saida).getParent());
            Files.writeString(Path.of(saida), atual);
            return;
        }
        assertThat(Path.of(System.getProperty("raiz.projeto"), "docs/openapi/reports-api/swagger.yaml"))
                .as("rode: mvn -f backend/pom.xml verify -Popenapi").hasContent(atual);
    }
}
