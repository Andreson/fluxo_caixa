package br.com.fluxocaixa.consolidation.domain.model;

import java.time.Instant;
import java.util.SortedSet;
import java.util.TreeSet;

/**
 * Até onde os lançamentos de uma empresa foram totalmente aplicados (D1).
 *
 * @param contigua maior sequência sem lacuna antes dela
 * @param adiantadas sequências aplicadas depois de uma lacuna
 * @param heartbeat última posição informada pelo lado de escrita, ou nulo
 * @param atualizadoAte instante até o qual não falta nenhum lançamento, ou nulo
 */
public record ControleConsolidacao(
        long contigua, SortedSet<Long> adiantadas, Heartbeat heartbeat, Instant atualizadoAte) {

    public record Heartbeat(long sequencia, Instant capturadoEm) {}

    public static ControleConsolidacao inicial() {
        return new ControleConsolidacao(0, new TreeSet<>(), null, null);
    }

    public ControleConsolidacao aplicar(long sequencia) {
        if (sequencia <= contigua) {
            return this;
        }
        SortedSet<Long> restantes = new TreeSet<>(adiantadas);
        restantes.add(sequencia);
        long nova = contigua;
        while (restantes.remove(nova + 1)) {
            nova++;
        }
        return new ControleConsolidacao(nova, restantes, heartbeat, atualizadoAte).avaliar();
    }

    /** Heartbeats podem chegar fora de ordem; vale o mais recente. */
    public ControleConsolidacao receber(Heartbeat novo) {
        if (heartbeat != null && !novo.capturadoEm().isAfter(heartbeat.capturadoEm())) {
            return this;
        }
        return new ControleConsolidacao(contigua, adiantadas, novo, atualizadoAte).avaliar();
    }

    private ControleConsolidacao avaliar() {
        return heartbeat != null && contigua >= heartbeat.sequencia()
                ? new ControleConsolidacao(contigua, adiantadas, heartbeat, heartbeat.capturadoEm())
                : this;
    }
}
