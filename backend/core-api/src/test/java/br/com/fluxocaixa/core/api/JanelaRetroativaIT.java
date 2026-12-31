package br.com.fluxocaixa.core.api;

import static org.mockito.Mockito.doReturn;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import br.com.fluxocaixa.core.IntegracaoBase;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** O dia corrente é o da empresa, e não o do servidor. */
class JanelaRetroativaIT extends IntegracaoBase {

    // 02:30 UTC do dia 10: ainda é dia 9 em São Paulo e já é 11:30 do dia 10 em Tóquio.
    private static final Instant VIRADA = Instant.parse("2026-03-10T02:30:00Z");

    @Test
    void usaOFusoDeCadaEmpresa() throws Exception {
        UUID toquio = UUID.randomUUID();
        UUID categoria = UUID.randomUUID();
        banco().sql("INSERT INTO empresa (id, razao_social, documento, fuso_horario) VALUES (?, 'Tóquio', ?, 'Asia/Tokyo')")
                .params(toquio, toquio.toString().substring(0, 18)).update();
        banco().sql("INSERT INTO empresa_sequencia (empresa_id) VALUES (?)").param(toquio).update();
        banco().sql("INSERT INTO categoria (id, empresa_id, nome) VALUES (?, ?, 'Vendas')")
                .params(categoria, toquio).update();
        doReturn(VIRADA).when(relogio).instant();

        String saoPaulo = operadorA();
        espera(201, saoPaulo, CATEGORIA_A, "2026-03-09");
        espera(422, saoPaulo, CATEGORIA_A, "2026-03-10");
        espera(201, saoPaulo, CATEGORIA_A, "2026-03-02");
        espera(422, saoPaulo, CATEGORIA_A, "2026-03-01");

        String emToquio = token("operador.t", toquio, "OPERADOR");
        espera(201, emToquio, categoria, "2026-03-10");
        espera(422, emToquio, categoria, "2026-03-11");
        espera(201, emToquio, categoria, "2026-03-03");
        espera(422, emToquio, categoria, "2026-03-02");
    }

    private void espera(int codigo, String token, UUID categoria, String data) throws Exception {
        mvc.perform(registrar(token, novaChave(), corpo("10.00", categoria, LocalDate.parse(data))))
                .andExpect(status().is(codigo));
    }
}
