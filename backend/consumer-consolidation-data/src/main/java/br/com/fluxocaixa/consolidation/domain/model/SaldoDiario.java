package br.com.fluxocaixa.consolidation.domain.model;

import java.math.BigDecimal;

/** Saldo de um dia com movimento. O fechamento é sempre derivado, e pode ser negativo. */
public record SaldoDiario(BigDecimal abertura, BigDecimal entradas, BigDecimal saidas, long quantidade) {

    public static SaldoDiario abrir(BigDecimal fechamentoAnterior) {
        return new SaldoDiario(fechamentoAnterior, BigDecimal.ZERO, BigDecimal.ZERO, 0);
    }

    public SaldoDiario aplicar(Movimento m) {
        return m.entrada()
                ? new SaldoDiario(abertura, entradas.add(m.valor()), saidas, quantidade + 1)
                : new SaldoDiario(abertura, entradas, saidas.add(m.valor()), quantidade + 1);
    }

    public BigDecimal fechamento() {
        return abertura.add(entradas).subtract(saidas);
    }

    public record Movimento(boolean entrada, BigDecimal valor) {

        /** Quanto o movimento soma à abertura e ao fechamento dos dias posteriores. */
        public BigDecimal efeito() {
            return entrada ? valor : valor.negate();
        }
    }
}
