package br.com.fluxocaixa.reports.api;

import static br.com.fluxocaixa.reports.api.Lancamentos.COMPRAS;
import static br.com.fluxocaixa.reports.api.Lancamentos.VENDAS;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.everyItem;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import br.com.fluxocaixa.reports.IntegracaoBase;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

class FiltrosAgrupamentoIT extends IntegracaoBase {

    private final UUID empresa = UUID.randomUUID();
    private final Lancamentos dados = new Lancamentos(PROJECOES, empresa);

    /** 01/12 é terça-feira; 07/12, segunda-feira. */
    private void conjunto() {
        dados.gravar("2026-12-01", "2026-12-01", "ENTRADA", VENDAS, "PIX", "100.00", null);
        dados.gravar("2026-12-01", "2026-12-01", "ENTRADA", VENDAS, "PIX", "0.10", null);
        dados.gravar("2026-12-01", "2026-12-01", "ENTRADA", VENDAS, "DINHEIRO", "20.00", null);
        dados.gravar("2026-12-07", "2026-12-07", "SAIDA", COMPRAS, "PIX", "30.00", null);
        dados.gravar("2026-12-07", "2026-12-07", "SAIDA", VENDAS, "PIX", "5.00", null);
        dados.saldo("2026-12-01", "0", "120.10", "0", "120.10");
        dados.saldo("2026-12-07", "120.10", "0", "35.00", "85.10");
    }

    @ParameterizedTest(name = "{0} {1} {2}")
    @CsvSource({
        "ENTRADA,,,          120.10, 0.00,  3",
        ",VENDAS,,           120.10, 5.00,  4",
        ",,PIX,              100.10, 35.00, 4",
        ",VENDAS,PIX,        100.10, 5.00,  3",
        "SAIDA,VENDAS,PIX,   0.00,   5.00,  1",
        "SAIDA,,DINHEIRO,    0.00,   0.00,  0"})
    void filtrosSeCombinamENaoMostramSaldo(
            String tipo, String categoria, String meio, String entradas, String saidas, int quantidade)
            throws Exception {
        conjunto();
        var consulta = saldo(gerente(empresa), "2026-12-01", "2026-12-31").param("group_by", "MONTH");
        if (tipo != null) {
            consulta.param("type", tipo);
        }
        if (categoria != null) {
            consulta.param("category_id", VENDAS.toString());
        }
        if (meio != null) {
            consulta.param("payment_method_code", meio);
        }

        mvc.perform(consulta).andExpect(status().isOk())
                .andExpect(jsonPath("$.filtered").value(true))
                .andExpect(jsonPath("$.items", hasSize(1)))
                .andExpect(jsonPath("$.items[0].opening_balance").value(nullValue()))
                .andExpect(jsonPath("$.items[0].closing_balance").value(nullValue()))
                .andExpect(jsonPath("$.items[0].total_credits").value(entradas))
                .andExpect(jsonPath("$.items[0].total_debits").value(saidas))
                .andExpect(jsonPath("$.items[0].count").value(quantidade));
    }

    @Test
    void semanasIncompletasUsamAberturaDoPrimeiroDiaEFechamentoDoUltimo() throws Exception {
        conjunto();

        mvc.perform(saldo(gerente(empresa), "2026-12-01", "2026-12-08").param("group_by", "WEEK"))
                .andExpect(jsonPath("$.filtered").value(false))
                .andExpect(jsonPath("$.items[*].period_start", contains("2026-12-01", "2026-12-07")))
                .andExpect(jsonPath("$.items[*].period_end", contains("2026-12-06", "2026-12-08")))
                .andExpect(jsonPath("$.items[*].opening_balance", contains("0.00", "120.10")))
                .andExpect(jsonPath("$.items[*].closing_balance", contains("120.10", "85.10")))
                .andExpect(jsonPath("$.items[*].net", contains("120.10", "-35.00")));
    }

    @Test
    void filtroPorDiaTemUmItemParaCadaDia() throws Exception {
        conjunto();

        mvc.perform(saldo(gerente(empresa), "2026-12-01", "2026-12-07").param("payment_method_code", "PIX"))
                .andExpect(jsonPath("$.items", hasSize(7)))
                .andExpect(jsonPath("$.items[*].closing_balance", everyItem(nullValue())))
                .andExpect(jsonPath("$.items[1].total_credits").value("0.00"));
    }

    @Test
    void totaisPorCategoriaEmOrdemAlfabetica() throws Exception {
        conjunto();

        mvc.perform(porCategoria())
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.freshness.status").value("INCOMPLETO"))
                .andExpect(jsonPath("$.items[*].category_name", contains("Compras", "Vendas")))
                .andExpect(jsonPath("$.items[*].net", contains("-30.00", "115.10")))
                .andExpect(jsonPath("$.items[1].category_id").value(VENDAS.toString()))
                .andExpect(jsonPath("$.items[1].count").value(4));
        mvc.perform(porCategoria().param("type", "ENTRADA").param("payment_method_code", "PIX"))
                .andExpect(jsonPath("$.items[*].total_credits", contains("100.10")));
        mvc.perform(porCategoria().param("category_id", VENDAS.toString())).andExpect(status().isBadRequest());
    }

    @ParameterizedTest
    @CsvSource({"type,OUTRO", "category_id,1", "payment_method_code,pix:x", "group_by,YEAR"})
    void recusaFiltroInvalido(String nome, String valor) throws Exception {
        mvc.perform(saldo(gerente(empresa), "2026-12-01", "2026-12-07").param(nome, valor))
                .andExpect(status().isBadRequest());
    }

    private MockHttpServletRequestBuilder porCategoria() {
        return get("/v1/reports/by-category").param("start_date", "2026-12-01").param("end_date", "2026-12-31")
                .header("Authorization", "Bearer " + gerente(empresa));
    }
}
