package br.com.fluxocaixa.reports.domain.model;

import br.com.fluxocaixa.reports.domain.exceptions.ConsultaInvalidaException;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;

/** Intervalo de dias, com início e fim incluídos. */
public record Periodo(LocalDate inicio, LocalDate fim) {

    public static final int MAXIMO_DIAS = 90;

    public Periodo {
        if (fim.isBefore(inicio)) {
            throw new ConsultaInvalidaException("A data final deve ser igual ou posterior à inicial.");
        }
        if (ChronoUnit.DAYS.between(inicio, fim) >= MAXIMO_DIAS) {
            throw new ConsultaInvalidaException("O período máximo é de " + MAXIMO_DIAS + " dias.");
        }
    }
}
