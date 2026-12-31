package br.com.fluxocaixa.consolidation.domain;

import static org.assertj.core.api.Assertions.assertThat;

import br.com.fluxocaixa.consolidation.domain.model.ControleConsolidacao;
import br.com.fluxocaixa.consolidation.domain.model.ControleConsolidacao.Heartbeat;
import java.time.Instant;
import org.junit.jupiter.api.Test;

class ControleConsolidacaoTest {

    private static final Instant T1 = Instant.parse("2026-12-30T10:00:00Z");
    private static final Instant T2 = T1.plusSeconds(15);

    @Test
    void sequenciaSoAvancaSemLacunas() {
        ControleConsolidacao c = ControleConsolidacao.inicial().aplicar(1).aplicar(3).aplicar(4);
        assertThat(c.contigua()).isEqualTo(1);
        assertThat(c.adiantadas()).containsExactly(3L, 4L);

        c = c.aplicar(2);
        assertThat(c.contigua()).isEqualTo(4);
        assertThat(c.adiantadas()).isEmpty();
    }

    @Test
    void repeticaoNaoMudaNada() {
        ControleConsolidacao c = ControleConsolidacao.inicial().aplicar(1).aplicar(3);

        assertThat(c.aplicar(1)).isEqualTo(c);
        assertThat(c.aplicar(3)).isEqualTo(c);
    }

    @Test
    void empresaSemLancamentosFicaAtualizada() {
        assertThat(ControleConsolidacao.inicial().atualizadoAte()).isNull();
        assertThat(ControleConsolidacao.inicial().receber(new Heartbeat(0, T1)).atualizadoAte()).isEqualTo(T1);
    }

    @Test
    void horarioCongelaComPendenciaEAvancaQuandoElaEAplicada() {
        ControleConsolidacao c = ControleConsolidacao.inicial().aplicar(1)
                .receber(new Heartbeat(1, T1)).receber(new Heartbeat(3, T2)).aplicar(3);
        assertThat(c.atualizadoAte()).isEqualTo(T1);

        assertThat(c.aplicar(2).atualizadoAte()).isEqualTo(T2);
    }

    @Test
    void heartbeatAntigoEIgnorado() {
        ControleConsolidacao c = ControleConsolidacao.inicial().receber(new Heartbeat(0, T2));

        assertThat(c.receber(new Heartbeat(0, T1))).isEqualTo(c);
    }
}
