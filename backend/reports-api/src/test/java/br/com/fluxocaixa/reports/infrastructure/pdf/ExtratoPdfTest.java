package br.com.fluxocaixa.reports.infrastructure.pdf;

import static org.assertj.core.api.Assertions.assertThat;

import br.com.fluxocaixa.reports.domain.model.LinhaExtrato;
import br.com.fluxocaixa.reports.domain.model.Periodo;
import br.com.fluxocaixa.reports.infrastructure.pdf.model.CabecalhoPdf;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.Arrays;
import java.util.List;
import java.util.stream.IntStream;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.text.PDFTextStripper;
import org.junit.jupiter.api.Test;

/** Lê o documento com outra biblioteca, como faria quem o recebe. */
class ExtratoPdfTest {

    private static final Periodo PERIODO = new Periodo(LocalDate.of(2026, 12, 1), LocalDate.of(2026, 12, 31));

    @Test
    void identificaODocumentoNoFusoDaEmpresa() throws IOException {
        String texto = texto(gerar(cabecalho("Padaria São João", null, null, null)));

        assertThat(texto).contains("Empresa: Padaria São João", "Período: 01/12/2026 a 31/12/2026", "Filtros: nenhum",
                "Atualizado até: 31/12/2026 às 08:59", "Emitido em: 31/12/2026 às 09:00 por gerente.a",
                "Página 1 de 1");
    }

    @Test
    void mostraOsFiltrosPeloNomeENuncaSaldo() throws IOException {
        String texto = texto(gerar(cabecalho(null, "SAIDA", "Compras", "Cartão de débito"), linha("SAIDA", "1.00", "x")));

        assertThat(texto).contains("Empresa: não informada",
                "Filtros: tipo Saída; categoria Compras; meio de pagamento Cartão de débito");
        assertThat(texto).doesNotContainIgnoringCase("saldo");
    }

    @Test
    void listaOsLancamentosESomaOsTotais() throws IOException {
        String texto = texto(gerar(semFiltro(), linha("ENTRADA", "1234.50", "Venda à vista"),
                linha("SAIDA", "2000.00", "Pão \"francês\"; café")));

        assertThat(texto).contains("Venda à vista", "1.234,50", "Pão \"francês\"; café", "-2.000,00",
                "R$ 1.234,50", "R$ -2.000,00", "R$ -765,50");
        assertThat(linhas(texto)).anyMatch(l -> l.startsWith("10/12/2026 Entrada Alimentação PIX")
                && l.endsWith("1.234,50 Liquidado"));
    }

    @Test
    void originalApareceEstornadoEOEstornoComoLancamentoProprio() throws IOException {
        LinhaExtrato original = new LinhaExtrato("a", LocalDate.of(2026, 12, 1), "ENTRADA", "Vendas", "PIX", "orig",
                new BigDecimal("10.00"), "ESTORNADO", LocalDateTime.of(2026, 12, 1, 9, 0), "op", null);
        LinhaExtrato estorno = new LinhaExtrato("b", LocalDate.of(2026, 12, 3), "SAIDA", "Vendas", "PIX", "devolução",
                new BigDecimal("10.00"), "LIQUIDADO", LocalDateTime.of(2026, 12, 3, 9, 0), "ge", "a");

        String texto = texto(gerar(semFiltro(), original, estorno));

        assertThat(linhas(texto)).anyMatch(l -> l.startsWith("01/12/2026") && l.endsWith("10,00 Estornado"))
                .anyMatch(l -> l.startsWith("03/12/2026") && l.endsWith("-10,00 Estorno"));
        assertThat(texto).contains("R$ 10,00", "R$ -10,00", "R$ 0,00");
    }

    @Test
    void semLancamentosAvisaEZeraOsTotais() throws IOException {
        assertThat(texto(gerar(semFiltro()))).contains("Não há lançamentos neste período.", "R$ 0,00");
    }

    @Test
    void textoLongoQuebraSemPerderNada() throws IOException {
        String palavras = "descrição comprida com muitas palavras ".repeat(6).trim();
        String semEspaco = "W".repeat(120);

        String texto = texto(gerar(semFiltro(), linha("ENTRADA", "1.00", palavras), linha("ENTRADA", "1.00", semEspaco)));

        assertThat(texto.replaceAll("\\s", "")).contains("W".repeat(12));
        assertThat(texto.chars().filter(c -> c == 'W').count()).isEqualTo(120);
        assertThat(texto.split("comprida", -1)).hasSize(7);
    }

    @Test
    void simboloQueAFonteNaoTemViraInterrogacaoEQuebraDeLinhaViraEspaco() throws IOException {
        assertThat(texto(gerar(semFiltro(), linha("ENTRADA", "1.00", "bolo 🎂 e\ncafé €"))))
                .contains("bolo ? e café €");
    }

    @Test
    void variasPaginasEmA4RepetemOCabecalhoENumeram() throws IOException {
        byte[] pdf = gerar(semFiltro(), IntStream.range(0, 1_000)
                .mapToObj(i -> linha("ENTRADA", "0.10", "item-" + i + ";")).toArray(LinhaExtrato[]::new));

        try (PDDocument d = Loader.loadPDF(pdf)) {
            int paginas = d.getNumberOfPages();
            assertThat(paginas).isGreaterThan(10);
            for (int i = 1; i <= paginas; i++) {
                PDFTextStripper leitor = new PDFTextStripper();
                leitor.setStartPage(i);
                leitor.setEndPage(i);
                assertThat(leitor.getText(d)).contains("Meio de pagamento", "Página " + i + " de " + paginas);
                assertThat(d.getPage(i - 1).getMediaBox().getWidth()).isCloseTo(PDRectangle.A4.getWidth(),
                        org.assertj.core.data.Offset.offset(1f));
            }
        }
        String texto = texto(pdf);
        assertThat(IntStream.range(0, 1_000)).allMatch(i -> texto.contains("item-" + i + ";"));
        assertThat(texto).contains("R$ 100,00");
    }

    private static CabecalhoPdf semFiltro() {
        return cabecalho("Empresa", null, null, null);
    }

    private static CabecalhoPdf cabecalho(String empresa, String tipo, String categoria, String meio) {
        return new CabecalhoPdf(empresa, PERIODO, tipo, categoria, meio, Instant.parse("2026-12-31T11:59:30Z"),
                Instant.parse("2026-12-31T12:00:00Z"), "gerente.a", ZoneId.of("America/Sao_Paulo"));
    }

    private static LinhaExtrato linha(String tipo, String valor, String descricao) {
        return new LinhaExtrato("id", LocalDate.of(2026, 12, 10), tipo, "Alimentação", "PIX", descricao,
                new BigDecimal(valor), "LIQUIDADO", LocalDateTime.of(2026, 12, 10, 9, 30), "operador.a", null);
    }

    private static byte[] gerar(CabecalhoPdf cabecalho, LinhaExtrato... linhas) throws IOException {
        ByteArrayOutputStream saida = new ByteArrayOutputStream();
        ExtratoPdf pdf = new ExtratoPdf(saida, cabecalho);
        Arrays.stream(linhas).forEach(pdf::escrever);
        pdf.concluir();
        return saida.toByteArray();
    }

    private static List<String> linhas(String texto) {
        return texto.lines().map(String::trim).toList();
    }

    private static String texto(byte[] pdf) throws IOException {
        try (PDDocument d = Loader.loadPDF(pdf)) {
            PDFTextStripper leitor = new PDFTextStripper();
            leitor.setSortByPosition(true);
            return leitor.getText(d);
        }
    }
}
