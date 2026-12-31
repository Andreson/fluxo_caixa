package br.com.fluxocaixa.core.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import br.com.fluxocaixa.core.domain.exceptions.EstornoRecusadoException;
import br.com.fluxocaixa.core.domain.exceptions.RegraNegocioException;
import br.com.fluxocaixa.core.domain.model.Estorno;
import br.com.fluxocaixa.core.domain.model.Lancamento;
import br.com.fluxocaixa.core.domain.model.StatusLancamento;
import br.com.fluxocaixa.core.domain.model.TipoLancamento;
import java.math.BigDecimal;
import java.time.LocalDate;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;

class EstornoTest {

    private static final LocalDate HOJE = LocalDate.of(2026, 12, 30);

    @ParameterizedTest
    @CsvSource({"ENTRADA, SAIDA", "SAIDA, ENTRADA"})
    void inverteOTipoPeloValorTotalNoDiaDeHoje(TipoLancamento tipo, TipoLancamento esperado) {
        // Sem limite de idade do original.
        Estorno estorno = Estorno.de(original(tipo, StatusLancamento.LIQUIDADO), false, " Erro ", HOJE);

        assertThat(estorno.lancamento()).isEqualTo(new Lancamento(
                esperado, StatusLancamento.LIQUIDADO, new BigDecimal("12.34"), HOJE, null));
        assertThat(estorno.motivo()).isEqualTo("Erro");
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = {"", "  "})
    void motivoEhObrigatorio(String motivo) {
        assertThatThrownBy(() -> Estorno.de(liquidado(), false, motivo, HOJE))
                .isInstanceOf(RegraNegocioException.class);
    }

    @Test
    void motivoTemLimite() {
        assertThat(Estorno.de(liquidado(), false, "x".repeat(200), HOJE).motivo()).hasSize(200);
        assertThatThrownBy(() -> Estorno.de(liquidado(), false, "x".repeat(201), HOJE))
                .isInstanceOf(RegraNegocioException.class);
    }

    @Test
    void recusaSegundoEstornoEEstornoDeEstorno() {
        Lancamento estornado = original(TipoLancamento.ENTRADA, StatusLancamento.ESTORNADO);

        assertThatThrownBy(() -> Estorno.de(estornado, false, "Erro", HOJE))
                .isInstanceOf(EstornoRecusadoException.class).hasMessageContaining("já foi estornado");
        assertThatThrownBy(() -> Estorno.de(liquidado(), true, "Erro", HOJE))
                .isInstanceOf(EstornoRecusadoException.class).hasMessageContaining("não pode ser estornado");
    }

    private static Lancamento liquidado() {
        return original(TipoLancamento.ENTRADA, StatusLancamento.LIQUIDADO);
    }

    private static Lancamento original(TipoLancamento tipo, StatusLancamento status) {
        return new Lancamento(tipo, status, new BigDecimal("12.34"), HOJE.minusYears(1), "Venda");
    }
}
