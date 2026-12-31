package br.com.fluxocaixa.reports.api.support;

import java.math.BigDecimal;
import java.math.RoundingMode;

/** Valores saem como texto com duas casas, para o cliente não perder precisão. */
public final class Dinheiro {

    private Dinheiro() {}

    public static String texto(BigDecimal valor) {
        return valor == null ? null : valor.setScale(2, RoundingMode.UNNECESSARY).toPlainString();
    }
}
