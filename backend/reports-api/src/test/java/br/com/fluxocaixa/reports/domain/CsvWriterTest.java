package br.com.fluxocaixa.reports.domain;

import static org.assertj.core.api.Assertions.assertThat;

import br.com.fluxocaixa.reports.domain.model.LinhaExtrato;
import br.com.fluxocaixa.reports.domain.services.CsvWriter;
import java.io.IOException;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class CsvWriterTest {

    private static final String CABECALHO = "\uFEFFdata;tipo;categoria;meio_pagamento;descricao;valor;status;"
            + "registrado_em;registrado_por;id;estorno_de_id\r\n";
    private final StringBuilder saida = new StringBuilder();

    @Test
    void semLancamentosTemSoOCabecalho() throws IOException {
        new CsvWriter(saida);

        assertThat(saida).hasToString(CABECALHO);
    }

    @Test
    void saidaENegativaEPreservaAcentosAspasESeparador() throws IOException {
        new CsvWriter(saida).escrever(linha("SAIDA", "Pão \"francês\"; café"));

        assertThat(saida).hasToString(CABECALHO + "2026-12-10;SAIDA;\"Alimentação\";\"PIX\";"
                + "\"Pão \"\"francês\"\"; café\";-1234,50;LIQUIDADO;2026-12-10T09:30:15;\"operador.a\";id-1;\r\n");
    }

    @ParameterizedTest
    @ValueSource(strings = {"=1+1", "+1", "-1", "@SUM(A1)", "\t=1", "  =1", "＝1"})
    void neutralizaFormulas(String texto) throws IOException {
        new CsvWriter(saida).escrever(linha("ENTRADA", texto));

        assertThat(saida.toString()).contains(";\"'" + texto + "\";1234,50;");
    }

    @Test
    void descricaoAusenteFicaVazia() throws IOException {
        new CsvWriter(saida).escrever(linha("ENTRADA", null));

        assertThat(saida.toString()).contains("\"PIX\";;1234,50");
    }

    private static LinhaExtrato linha(String tipo, String descricao) {
        return new LinhaExtrato("id-1", LocalDate.of(2026, 12, 10), tipo, "Alimentação", "PIX", descricao,
                new BigDecimal("1234.50"), "LIQUIDADO", LocalDateTime.of(2026, 12, 10, 9, 30, 15), "operador.a", null);
    }
}
