package br.com.fluxocaixa.consolidation.domain;

import static org.assertj.core.api.Assertions.assertThat;

import br.com.fluxocaixa.consolidation.domain.model.SaldoDiario;
import br.com.fluxocaixa.consolidation.domain.model.SaldoDiario.Movimento;
import java.math.BigDecimal;
import org.junit.jupiter.api.Test;

class SaldoDiarioTest {

    private static final Movimento ENTRADA_100 = new Movimento(true, new BigDecimal("100.00"));
    private static final Movimento SAIDA_130 = new Movimento(false, new BigDecimal("130.00"));

    @Test
    void fechamentoPodeFicarNegativo() {
        SaldoDiario dia = SaldoDiario.abrir(BigDecimal.ZERO).aplicar(ENTRADA_100).aplicar(SAIDA_130);

        assertThat(dia.abertura()).isEqualByComparingTo("0");
        assertThat(dia.entradas()).isEqualByComparingTo("100.00");
        assertThat(dia.saidas()).isEqualByComparingTo("130.00");
        assertThat(dia.fechamento()).isEqualByComparingTo("-30.00");
        assertThat(dia.quantidade()).isEqualTo(2);
    }

    @Test
    void aOrdemNaoMudaOResultado() {
        SaldoDiario inicial = SaldoDiario.abrir(new BigDecimal("0.10"));

        assertThat(inicial.aplicar(SAIDA_130).aplicar(ENTRADA_100))
                .isEqualTo(inicial.aplicar(ENTRADA_100).aplicar(SAIDA_130));
    }

    @Test
    void efeitoNosDiasPosterioresTemOSinalDoMovimento() {
        assertThat(ENTRADA_100.efeito()).isEqualByComparingTo("100.00");
        assertThat(SAIDA_130.efeito()).isEqualByComparingTo("-130.00");
    }
}
