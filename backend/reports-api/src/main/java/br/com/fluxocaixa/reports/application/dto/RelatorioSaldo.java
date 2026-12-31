package br.com.fluxocaixa.reports.application.dto;

import br.com.fluxocaixa.reports.domain.model.AgrupadorPeriodo;
import br.com.fluxocaixa.reports.domain.model.Periodo;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/**
 * Relatório de um período, em itens contíguos. A situação de atualidade não entra: ela depende da hora da resposta.
 *
 * @param filtrado com filtro, os itens não têm abertura nem fechamento
 */
public record RelatorioSaldo(Instant atualizadoAte, String fuso, boolean filtrado, List<Item> itens) {

    public record Item(
            LocalDate inicio, LocalDate fim, BigDecimal abertura, BigDecimal entradas, BigDecimal saidas,
            BigDecimal fechamento, long quantidade, List<LancamentoTardio> tardios) {}

    /** Lançamento registrado depois do dia a que se refere. */
    public record LancamentoTardio(
            UUID id, String tipo, BigDecimal valor, LocalDate data, LocalDate dataRegistro, Instant criadoEm) {

        /** Mudou o saldo de um dia que já estava encerrado quando foi registrado (D4). */
        public boolean alterouSaldo(LocalDate dia) {
            return !data.isAfter(dia) && dia.isBefore(dataRegistro);
        }
    }

    /** A abertura do grupo é a do primeiro dia, e o fechamento é o do último. */
    public RelatorioSaldo agrupar(AgrupadorPeriodo agrupador) {
        if (agrupador == AgrupadorPeriodo.DAY || itens.isEmpty()) {
            return this;
        }
        Periodo total = new Periodo(itens.getFirst().inicio(), itens.getLast().fim());
        return new RelatorioSaldo(atualizadoAte, fuso, filtrado, agrupador.dividir(total).stream()
                .map(grupo -> somar(grupo, itens.stream()
                        .filter(i -> !i.inicio().isBefore(grupo.inicio()) && !i.fim().isAfter(grupo.fim())).toList()))
                .toList());
    }

    private static Item somar(Periodo grupo, List<Item> dias) {
        return new Item(grupo.inicio(), grupo.fim(), dias.getFirst().abertura(),
                dias.stream().map(Item::entradas).reduce(BigDecimal.ZERO, BigDecimal::add),
                dias.stream().map(Item::saidas).reduce(BigDecimal.ZERO, BigDecimal::add),
                dias.getLast().fechamento(),
                dias.stream().mapToLong(Item::quantidade).sum(),
                dias.stream().flatMap(d -> d.tardios().stream()).distinct().toList());
    }
}
