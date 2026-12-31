package br.com.fluxocaixa.consolidation;

import static org.assertj.core.api.Assertions.assertThat;

import br.com.fluxocaixa.consolidation.application.usecases.ConsolidarLancamento;
import br.com.fluxocaixa.events.TransactionEvent;
import java.util.List;
import java.util.UUID;
import org.bson.Document;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;

class EstornoConsolidacaoIT extends ConsolidacaoBase {

    @Autowired
    private ConsolidarLancamento consolidar;

    @ParameterizedTest(name = "estorno chega antes: {0}")
    @ValueSource(booleans = {false, true})
    void estornoContaNoProprioDiaEMarcaOOriginal(boolean estornoAntes) {
        UUID empresa = UUID.randomUUID();
        TransactionEvent original = lancamento(empresa, 1, "ENTRADA", "80.00", DIA);
        TransactionEvent estorno = estorno(original, 2, DIA.plusDays(1));

        (estornoAntes ? List.of(estorno, original) : List.of(original, estorno)).forEach(consolidar::executar);

        List<Document> dias = saldos(empresa);
        assertThat(dias).hasSize(2);
        assertThat(decimal(dias.get(0), "saldoFechamento")).isEqualByComparingTo("80.00");
        assertThat(decimal(dias.get(1), "totalSaidas")).isEqualByComparingTo("80.00");
        assertThat(decimal(dias.get(1), "saldoFechamento")).isEqualByComparingTo("0.00");
        assertThat(extrato(original.lancamentoId())).containsEntry("status", "ESTORNADO");
        assertThat(extrato(estorno.lancamentoId())).containsEntry("status", "LIQUIDADO");
    }
}
