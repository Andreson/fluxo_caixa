package br.com.fluxocaixa.consolidation;

import static org.assertj.core.api.Assertions.assertThat;

import br.com.fluxocaixa.consolidation.application.usecases.ConsolidarLancamento;
import br.com.fluxocaixa.events.TransactionEvent;
import java.util.List;
import java.util.UUID;
import org.bson.Document;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

class RetroativoIT extends ConsolidacaoBase {

    @Autowired
    private ConsolidarLancamento consolidar;

    @Test
    void recalculaODiaEOsSeguintesSemMexerNosAnteriores() {
        UUID empresa = UUID.randomUUID();
        consolidar.executar(lancamento(empresa, 1, "ENTRADA", "10.00", DIA));
        consolidar.executar(lancamento(empresa, 2, "ENTRADA", "20.00", DIA.plusDays(4)));

        // O dia do retroativo ainda não tinha movimento.
        TransactionEvent retroativo = lancamento(empresa, 3, "SAIDA", "50.00", DIA.plusDays(2));
        consolidar.executar(retroativo);

        List<Document> dias = saldos(empresa);
        assertThat(dias).extracting(d -> d.getString("dataReferencia"))
                .containsExactly("2026-12-10", "2026-12-12", "2026-12-14");
        assertThat(dias).extracting(d -> decimal(d, "saldoAbertura").intValueExact()).containsExactly(0, 10, -40);
        assertThat(dias).extracting(d -> decimal(d, "saldoFechamento").intValueExact()).containsExactly(10, -40, -20);
        assertThat(extrato(retroativo.lancamentoId())).containsEntry("retroativo", true)
                .containsEntry("dataRegistro", "2026-12-15");
    }

    @Test
    void lancamentoDoProprioDiaNaoERetroativo() {
        TransactionEvent hoje = lancamento(UUID.randomUUID(), 1, "ENTRADA", "10.00", DIA.plusDays(5));
        consolidar.executar(hoje);

        assertThat(extrato(hoje.lancamentoId())).containsEntry("retroativo", false);
    }
}
