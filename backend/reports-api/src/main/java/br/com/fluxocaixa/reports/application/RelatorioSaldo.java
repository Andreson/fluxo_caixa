package br.com.fluxocaixa.reports.application;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/** Saldo de um período, dia a dia. A situação de atualidade não entra: ela depende da hora da resposta. */
public record RelatorioSaldo(Instant atualizadoAte, String fuso, List<Dia> dias) {

    public record Dia(
            LocalDate data, BigDecimal abertura, BigDecimal entradas, BigDecimal saidas, BigDecimal fechamento,
            long quantidade, List<LancamentoTardio> tardios) {}

    /** Lançamento registrado depois do dia a que se refere. */
    public record LancamentoTardio(
            UUID id, String tipo, BigDecimal valor, LocalDate data, LocalDate dataRegistro, Instant criadoEm) {

        /** Mudou o saldo de um dia que já estava encerrado quando foi registrado (D4). */
        public boolean alterou(LocalDate dia) {
            return !data.isAfter(dia) && dia.isBefore(dataRegistro);
        }
    }
}
