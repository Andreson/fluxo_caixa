package br.com.fluxocaixa.reports.api;

import static br.com.fluxocaixa.reports.api.Lancamentos.COMPRAS;
import static br.com.fluxocaixa.reports.api.Lancamentos.VENDAS;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;

import br.com.fluxocaixa.reports.IntegracaoBase;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class SaldoAlteradoIT extends IntegracaoBase {

    private final UUID empresa = UUID.randomUUID();
    private final Lancamentos dados = new Lancamentos(PROJECOES, empresa);

    @Test
    void sinalizaSoOsDiasJaEncerradosEListaACausa() throws Exception {
        String id = dados.gravar("2026-12-02", "2026-12-04", "SAIDA", VENDAS, "PIX", "9.90", null);
        dados.gravar("2026-12-01", "2026-12-01", "SAIDA", VENDAS, "PIX", "1.00", null);

        mvc.perform(saldo(gerente(empresa), "2026-12-01", "2026-12-04"))
                .andExpect(jsonPath("$.items[*].changed_after_close", contains(false, true, true, false)))
                .andExpect(jsonPath("$.items[2].late_transactions[0].id").value(id))
                .andExpect(jsonPath("$.items[2].late_transactions[0].amount").value("9.90"));
    }

    @Test
    void causaAnteriorAoPeriodoTambemAparece() throws Exception {
        String id = dados.gravar("2026-12-02", "2026-12-04", "SAIDA", VENDAS, "PIX", "9.90", null);

        mvc.perform(saldo(gerente(empresa), "2026-12-03", "2026-12-04"))
                .andExpect(jsonPath("$.items[0].late_transactions[*].id", contains(id)));
    }

    @Test
    void grupoNaoRepeteACausaEFiltroSoConsideraORecorte() throws Exception {
        dados.gravar("2026-12-02", "2026-12-04", "SAIDA", VENDAS, "PIX", "9.90", null);

        mvc.perform(saldo(gerente(empresa), "2026-12-01", "2026-12-04").param("group_by", "MONTH"))
                .andExpect(jsonPath("$.items[0].late_transactions", hasSize(1)));
        mvc.perform(saldo(gerente(empresa), "2026-12-01", "2026-12-04").param("category_id", VENDAS.toString()))
                .andExpect(jsonPath("$.items[*].changed_after_close", contains(false, true, false, false)));
        mvc.perform(saldo(gerente(empresa), "2026-12-01", "2026-12-04").param("category_id", COMPRAS.toString()))
                .andExpect(jsonPath("$.items[*].changed_after_close", contains(false, false, false, false)));
    }
}
