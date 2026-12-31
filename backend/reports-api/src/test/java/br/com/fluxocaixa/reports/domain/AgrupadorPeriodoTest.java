package br.com.fluxocaixa.reports.domain;

import static org.assertj.core.api.Assertions.assertThat;

import br.com.fluxocaixa.reports.domain.model.AgrupadorPeriodo;
import br.com.fluxocaixa.reports.domain.model.Periodo;
import java.time.LocalDate;
import org.junit.jupiter.api.Test;

class AgrupadorPeriodoTest {

    @Test
    void semanaComecaNaSegundaESemanasIncompletasFicamNoPeriodo() {
        // 2026-12-02 é quarta-feira; 2026-12-15 é terça-feira.
        assertThat(AgrupadorPeriodo.WEEK.dividir(periodo("2026-12-02", "2026-12-15"))).containsExactly(
                periodo("2026-12-02", "2026-12-06"), periodo("2026-12-07", "2026-12-13"),
                periodo("2026-12-14", "2026-12-15"));
    }

    @Test
    void mesesIncompletosNaViradaDoAno() {
        assertThat(AgrupadorPeriodo.MONTH.dividir(periodo("2026-12-20", "2027-02-03"))).containsExactly(
                periodo("2026-12-20", "2026-12-31"), periodo("2027-01-01", "2027-01-31"),
                periodo("2027-02-01", "2027-02-03"));
    }

    @Test
    void umDiaFormaUmGrupoEmQualquerAgrupamento() {
        for (AgrupadorPeriodo a : AgrupadorPeriodo.values()) {
            assertThat(a.dividir(periodo("2026-12-06", "2026-12-06")))
                    .containsExactly(periodo("2026-12-06", "2026-12-06"));
        }
    }

    private static Periodo periodo(String inicio, String fim) {
        return new Periodo(LocalDate.parse(inicio), LocalDate.parse(fim));
    }
}
