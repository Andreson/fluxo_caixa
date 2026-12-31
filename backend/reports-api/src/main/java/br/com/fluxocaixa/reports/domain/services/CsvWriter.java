package br.com.fluxocaixa.reports.domain.services;

import br.com.fluxocaixa.reports.domain.model.LinhaExtrato;
import java.io.IOException;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Arrays;
import java.util.stream.Collectors;

/**
 * CSV que o Excel em português abre sem ajustes: UTF-8 com BOM, separador ";" e vírgula decimal.
 * Valores de saída são negativos, para que a soma da coluna seja o resultado do período.
 */
public final class CsvWriter {

    private static final String FIM_DE_LINHA = "\r\n";
    private final Appendable saida;

    public CsvWriter(Appendable saida) throws IOException {
        this.saida = saida;
        saida.append('\uFEFF');
        linha("data", "tipo", "categoria", "meio_pagamento", "descricao", "valor", "status", "registrado_em",
                "registrado_por", "id", "estorno_de_id");
    }

    public void escrever(LinhaExtrato l) throws IOException {
        BigDecimal valor = "SAIDA".equals(l.tipo()) ? l.valor().negate() : l.valor();
        linha(l.data().toString(), l.tipo(), texto(l.categoria()), texto(l.meioPagamento()), texto(l.descricao()),
                valor.setScale(2, RoundingMode.UNNECESSARY).toPlainString().replace('.', ','), l.status(),
                l.registradoEm().toString(), texto(l.registradoPor()), l.id(),
                l.estornoDeId() == null ? "" : l.estornoDeId());
    }

    private void linha(String... campos) throws IOException {
        saida.append(Arrays.stream(campos).collect(Collectors.joining(";"))).append(FIM_DE_LINHA);
    }

    /** O apóstrofo inicial faz a planilha tratar o conteúdo como texto, e não como fórmula. */
    private static String texto(String valor) {
        if (valor == null) {
            return "";
        }
        String inicio = valor.stripLeading();
        boolean formula = !valor.isEmpty() && "\t\r\n".indexOf(valor.charAt(0)) >= 0
                || !inicio.isEmpty() && "=+-@＝＋－＠".indexOf(inicio.charAt(0)) >= 0;
        return '"' + (formula ? "'" : "") + valor.replace("\"", "\"\"") + '"';
    }
}
