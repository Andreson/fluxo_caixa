package br.com.fluxocaixa.reports.domain.model;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.temporal.TemporalAdjusters;
import java.util.ArrayList;
import java.util.List;

/** Divide um período em dias, semanas (de segunda a domingo) ou meses, sem sair dos limites dele. */
public enum AgrupadorPeriodo {
    DAY,
    WEEK,
    MONTH;

    public List<Periodo> dividir(Periodo periodo) {
        List<Periodo> grupos = new ArrayList<>();
        for (LocalDate inicio = periodo.inicio(); !inicio.isAfter(periodo.fim()); ) {
            LocalDate ultimo = ultimoDia(inicio);
            LocalDate fim = ultimo.isAfter(periodo.fim()) ? periodo.fim() : ultimo;
            grupos.add(new Periodo(inicio, fim));
            inicio = fim.plusDays(1);
        }
        return grupos;
    }

    private LocalDate ultimoDia(LocalDate dia) {
        return switch (this) {
            case DAY -> dia;
            case WEEK -> dia.with(TemporalAdjusters.nextOrSame(DayOfWeek.SUNDAY));
            case MONTH -> dia.with(TemporalAdjusters.lastDayOfMonth());
        };
    }
}
