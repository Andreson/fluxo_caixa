package br.com.fluxocaixa.reports.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import br.com.fluxocaixa.reports.IntegracaoBase;
import java.util.UUID;
import org.bson.Document;
import org.bson.types.Decimal128;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.health.actuate.endpoint.HealthEndpoint;
import org.springframework.boot.health.contributor.Status;
import org.springframework.test.context.TestPropertySource;

/** Com CACHE_HABILITADO=false, cada consulta lê o MongoDB e o Redis sai da verificação de saúde. */
@TestPropertySource(properties = "app.cache.habilitado=false")
class CacheDesligadoIT extends IntegracaoBase {

    @Autowired
    private HealthEndpoint saude;

    @Test
    void semCacheMostraOValorNovoNaConsultaSeguinteMesmoSemRedis() throws Exception {
        UUID empresa = UUID.randomUUID();
        pausar(REDIS);
        try {
            for (String valor : new String[] {"100.00", "250.00"}) {
                PROJECOES.save(new Document("_id", empresa + "#2026-12-01")
                        .append("empresaId", empresa.toString()).append("dataReferencia", "2026-12-01")
                        .append("saldoAbertura", Decimal128.parse("0")).append("totalEntradas", Decimal128.parse(valor))
                        .append("totalSaidas", Decimal128.parse("0")).append("saldoFechamento", Decimal128.parse(valor))
                        .append("quantidadeLancamentos", 1L), "saldo_diario_consolidado");
                mvc.perform(saldo(gerente(empresa), "2026-12-01", "2026-12-01"))
                        .andExpect(status().isOk())
                        .andExpect(jsonPath("$.items[0].closing_balance").value(valor));
            }
            assertThat(saude.health().getStatus()).isEqualTo(Status.UP);
        } finally {
            retomar(REDIS);
        }
    }
}
