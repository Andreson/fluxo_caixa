package br.com.fluxocaixa.core.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import br.com.fluxocaixa.core.domain.exceptions.RegraNegocioException;
import br.com.fluxocaixa.core.domain.model.Lancamento;
import br.com.fluxocaixa.core.domain.model.TipoLancamento;
import java.math.BigDecimal;
import java.time.LocalDate;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class JanelaRetroativaTest {

    private static final LocalDate HOJE = LocalDate.of(2027, 1, 3); // a janela cruza a virada do ano

    @ParameterizedTest
    @ValueSource(ints = {0, 1, 7})
    void aceitaDeHojeAte7DiasAtras(int diasAtras) {
        assertThat(registrar(HOJE.minusDays(diasAtras)).data()).isEqualTo(HOJE.minusDays(diasAtras));
    }

    @ParameterizedTest
    @ValueSource(ints = {-1, 8, 365})
    void recusaFuturaOuAlemDaJanela(int diasAtras) {
        assertThatThrownBy(() -> registrar(HOJE.minusDays(diasAtras)))
                .isInstanceOfSatisfying(RegraNegocioException.class,
                        e -> assertThat(e.codigo()).isEqualTo("data-invalida"));
    }

    private static Lancamento registrar(LocalDate data) {
        return Lancamento.registrar(TipoLancamento.SAIDA, BigDecimal.ONE, data, null, HOJE);
    }
}
