package br.com.fluxocaixa.core.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import br.com.fluxocaixa.core.domain.exceptions.RegraNegocioException;
import br.com.fluxocaixa.core.domain.model.Lancamento;
import br.com.fluxocaixa.core.domain.model.StatusLancamento;
import br.com.fluxocaixa.core.domain.model.TipoLancamento;
import java.math.BigDecimal;
import java.time.LocalDate;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

class LancamentoTest {

    private static final LocalDate HOJE = LocalDate.of(2026, 12, 30);

    @ParameterizedTest
    @CsvSource({"100, 100.00", "0.01, 0.01", "10.5, 10.50", "10.500, 10.50", "9999999999999.99, 9999999999999.99"})
    void normalizaValorParaDuasCasas(BigDecimal enviado, String esperado) {
        Lancamento l = registrar(enviado, HOJE, null);

        assertThat(l.valor().toPlainString()).isEqualTo(esperado);
        assertThat(l.status()).isEqualTo(StatusLancamento.LIQUIDADO);
        assertThat(l.tipo()).isEqualTo(TipoLancamento.ENTRADA);
    }

    @ParameterizedTest
    @ValueSource(strings = {"0", "0.00", "-1", "0.001", "10.999", "10000000000000"})
    void recusaValorInvalido(BigDecimal valor) {
        recusa("valor-invalido", valor, HOJE, null);
    }

    @Test
    void descricaoEhOpcionalELimitada() {
        assertThat(registrar(BigDecimal.TEN, HOJE, "  ").descricao()).isNull();
        assertThat(registrar(BigDecimal.TEN, HOJE, " Venda ").descricao()).isEqualTo("Venda");
        assertThat(registrar(BigDecimal.TEN, HOJE, "x".repeat(200)).descricao()).hasSize(200);
        recusa("descricao-invalida", BigDecimal.TEN, HOJE, "x".repeat(201));
    }

    private static Lancamento registrar(BigDecimal valor, LocalDate data, String descricao) {
        return Lancamento.registrar(TipoLancamento.ENTRADA, valor, data, descricao, HOJE);
    }

    private static void recusa(String codigo, BigDecimal valor, LocalDate data, String descricao) {
        assertThatThrownBy(() -> registrar(valor, data, descricao))
                .isInstanceOfSatisfying(RegraNegocioException.class, e -> assertThat(e.codigo()).isEqualTo(codigo));
    }
}
