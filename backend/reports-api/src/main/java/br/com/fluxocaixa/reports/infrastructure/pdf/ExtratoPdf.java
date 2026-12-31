package br.com.fluxocaixa.reports.infrastructure.pdf;

import br.com.fluxocaixa.reports.domain.model.LinhaExtrato;
import br.com.fluxocaixa.reports.infrastructure.pdf.model.CabecalhoPdf;
import java.awt.Color;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.math.BigDecimal;
import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.text.Normalizer;
import java.time.Instant;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import org.openpdf.text.Document;
import org.openpdf.text.Element;
import org.openpdf.text.Font;
import org.openpdf.text.Image;
import org.openpdf.text.PageSize;
import org.openpdf.text.Paragraph;
import org.openpdf.text.Phrase;
import org.openpdf.text.pdf.BaseFont;
import org.openpdf.text.pdf.PdfContentByte;
import org.openpdf.text.pdf.PdfName;
import org.openpdf.text.pdf.PdfPCell;
import org.openpdf.text.pdf.PdfPTable;
import org.openpdf.text.pdf.PdfPageEventHelper;
import org.openpdf.text.pdf.PdfString;
import org.openpdf.text.pdf.PdfTemplate;
import org.openpdf.text.pdf.PdfWriter;

/**
 * Extrato em A4, gravado à medida que as linhas chegam. Os totais são somados das próprias linhas e preenchidos no
 * topo ao final; assim, sempre coincidem com o que está listado. O documento só é válido depois de {@link #concluir()}.
 */
public final class ExtratoPdf {

    private static final Locale BRASIL = Locale.forLanguageTag("pt-BR");
    private static final DateTimeFormatter DATA = DateTimeFormatter.ofPattern("dd/MM/yyyy");
    private static final DateTimeFormatter DATA_HORA = DateTimeFormatter.ofPattern("dd/MM/yyyy 'às' HH:mm");
    private static final byte[] NORMAL = fonte("Regular");
    private static final byte[] NEGRITO = fonte("Bold");
    private static final Color TINTA = new Color(0x0A, 0x2A, 0x33);
    private static final Color LINHA = new Color(0xC9, 0xD5, 0xD9);
    private static final Color FUNDO = new Color(0xE4, 0xEB, 0xED);
    private static final String[] COLUNAS = {
        "Data", "Tipo", "Categoria", "Meio de pagamento", "Descrição", "Valor (R$)", "Situação"
    };
    private static final float MARGEM = 36;
    private static final float LARGURA = PageSize.A4.getWidth() - 2 * MARGEM;
    private static final float ALTURA_TOTAIS = 40;
    /** Linhas mantidas na memória antes de ir para o arquivo. */
    private static final int LOTE = 200;

    private final DecimalFormat valor = new DecimalFormat("#,##0.00;-#,##0.00", DecimalFormatSymbols.getInstance(BRASIL));
    private final Document documento = new Document(PageSize.A4, MARGEM, MARGEM, MARGEM, 48);
    private final BaseFont normal;
    private final BaseFont negrito;
    private final PdfTemplate totais;
    private PdfPTable tabela;
    private BigDecimal entradas = BigDecimal.ZERO;
    private BigDecimal saidas = BigDecimal.ZERO;
    private long quantidade;

    public ExtratoPdf(OutputStream saida, CabecalhoPdf cabecalho) throws IOException {
        normal = BaseFont.createFont("normal.ttf", BaseFont.IDENTITY_H, true, false, NORMAL, null);
        negrito = BaseFont.createFont("negrito.ttf", BaseFont.IDENTITY_H, true, false, NEGRITO, null);
        PdfWriter escritor = PdfWriter.getInstance(documento, saida);
        escritor.setPageEvent(new Rodape());
        escritor.getExtraCatalog().put(PdfName.LANG, new PdfString("pt-BR"));
        documento.addTitle("Extrato de lançamentos");
        documento.open();
        totais = escritor.getDirectContent().createTemplate(LARGURA, ALTURA_TOTAIS);
        identificar(cabecalho);
    }

    public void escrever(LinhaExtrato l) {
        boolean saida = "SAIDA".equals(l.tipo());
        if (tabela == null) {
            tabela = novaTabela();
        }
        celula(l.data().format(DATA), Element.ALIGN_LEFT);
        celula(saida ? "Saída" : "Entrada", Element.ALIGN_LEFT);
        celula(l.categoria(), Element.ALIGN_LEFT);
        celula(l.meioPagamento(), Element.ALIGN_LEFT);
        celula(l.descricao(), Element.ALIGN_LEFT);
        celula(valor.format(saida ? l.valor().negate() : l.valor()), Element.ALIGN_RIGHT);
        celula(situacao(l), Element.ALIGN_LEFT);
        if (saida) {
            saidas = saidas.add(l.valor());
        } else {
            entradas = entradas.add(l.valor());
        }
        if (++quantidade % LOTE == 0) {
            documento.add(tabela);
        }
    }

    public void concluir() {
        if (tabela == null) {
            Paragraph vazio = new Paragraph("Não há lançamentos neste período.", new Font(normal, 10, Font.NORMAL, TINTA));
            vazio.setSpacingBefore(12);
            documento.add(vazio);
        } else {
            tabela.setComplete(true);
            documento.add(tabela);
        }
        preencherTotais();
        documento.close();
    }

    private void identificar(CabecalhoPdf c) throws IOException {
        documento.add(new Paragraph("Extrato de lançamentos", new Font(negrito, 16, Font.NORMAL, TINTA)));
        campo("Empresa", c.empresa() == null ? "não informada" : c.empresa());
        campo("Período", c.periodo().inicio().format(DATA) + " a " + c.periodo().fim().format(DATA));
        campo("Filtros", filtros(c));
        campo("Atualizado até", c.atualizadoAte() == null ? "não disponível" : instante(c.atualizadoAte(), c));
        campo("Emitido em", instante(c.emitidoEm(), c) + " por " + c.emitidoPor());
        Image reserva = Image.getInstance(totais);
        reserva.setSpacingBefore(10);
        documento.add(reserva);
    }

    private void campo(String nome, String texto) {
        Paragraph p = new Paragraph(13);
        p.add(new Phrase(nome + ": ", new Font(negrito, 9, Font.NORMAL, TINTA)));
        p.add(new Phrase(imprimivel(texto), new Font(normal, 9, Font.NORMAL, TINTA)));
        documento.add(p);
    }

    private static String filtros(CabecalhoPdf c) {
        List<String> ativos = new ArrayList<>();
        if (c.tipo() != null) {
            ativos.add("tipo " + ("SAIDA".equals(c.tipo()) ? "Saída" : "Entrada"));
        }
        if (c.categoria() != null) {
            ativos.add("categoria " + c.categoria());
        }
        if (c.meioPagamento() != null) {
            ativos.add("meio de pagamento " + c.meioPagamento());
        }
        return ativos.isEmpty() ? "nenhum" : String.join("; ", ativos);
    }

    private static String instante(Instant quando, CabecalhoPdf c) {
        return quando.atZone(c.fuso()).format(DATA_HORA);
    }

    /** O estorno é um lançamento próprio, no dia em que foi feito. */
    private static String situacao(LinhaExtrato l) {
        if (l.estornoDeId() != null) {
            return "Estorno";
        }
        return "ESTORNADO".equals(l.status()) ? "Estornado" : "Liquidado";
    }

    private PdfPTable novaTabela() {
        PdfPTable t = new PdfPTable(new float[] {54, 42, 82, 84, 132, 72, 57});
        t.setWidthPercentage(100);
        t.setSpacingBefore(8);
        t.setHeaderRows(1);
        t.setComplete(false);
        for (int i = 0; i < COLUNAS.length; i++) {
            PdfPCell c = new PdfPCell(new Phrase(COLUNAS[i], new Font(negrito, 8, Font.NORMAL, TINTA)));
            c.setBackgroundColor(FUNDO);
            formatar(c, i == 5 ? Element.ALIGN_RIGHT : Element.ALIGN_LEFT);
            t.addCell(c);
        }
        return t;
    }

    private void celula(String texto, int alinhamento) {
        PdfPCell c = new PdfPCell(new Phrase(imprimivel(texto), new Font(normal, 8, Font.NORMAL, TINTA)));
        formatar(c, alinhamento);
        tabela.addCell(c);
    }

    private static void formatar(PdfPCell c, int alinhamento) {
        c.setHorizontalAlignment(alinhamento);
        c.setBorder(PdfPCell.BOTTOM);
        c.setBorderColor(LINHA);
        c.setPadding(4);
    }

    private void preencherTotais() {
        String[][] itens = {
            {"Entradas", "R$ " + valor.format(entradas)},
            {"Saídas", "R$ " + valor.format(saidas.negate())},
            {"Resultado", "R$ " + valor.format(entradas.subtract(saidas))},
            {"Lançamentos", String.valueOf(quantidade)},
        };
        totais.setColorFill(FUNDO);
        totais.rectangle(0, 0, LARGURA, ALTURA_TOTAIS);
        totais.fill();
        totais.setColorFill(TINTA);
        float coluna = LARGURA / itens.length;
        for (int i = 0; i < itens.length; i++) {
            texto(totais, normal, 8, itens[i][0], i * coluna + 8, 25);
            // Um valor muito grande diminui a letra em vez de invadir a coluna ao lado.
            float tamanho = Math.min(11, 11 * (coluna - 12) / negrito.getWidthPoint(itens[i][1], 11));
            texto(totais, negrito, tamanho, itens[i][1], i * coluna + 8, 10);
        }
    }

    private static void texto(PdfContentByte destino, BaseFont fonte, float tamanho, String texto, float x, float y) {
        destino.beginText();
        destino.setFontAndSize(fonte, tamanho);
        destino.setTextMatrix(x, y);
        destino.showText(texto);
        destino.endText();
    }

    /** A biblioteca omite em silêncio o que a fonte não tem, como emojis; aqui vira "?". */
    private String imprimivel(String texto) {
        if (texto == null) {
            return "";
        }
        StringBuilder s = new StringBuilder();
        Normalizer.normalize(texto, Normalizer.Form.NFC).codePoints().forEach(c -> {
            if (Character.isWhitespace(c) || Character.isISOControl(c)) {
                s.append(' ');
            } else if (Character.getType(c) != Character.FORMAT && c != 0xFE0F) {
                s.appendCodePoint(normal.charExists(c) ? c : '?');
            }
        });
        return s.toString();
    }

    private static byte[] fonte(String estilo) {
        try (InputStream arquivo = ExtratoPdf.class.getResourceAsStream("/liberation/LiberationSans-" + estilo + ".ttf")) {
            return arquivo.readAllBytes();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** "Página X de Y": o total só é conhecido no fim, então o lugar dele fica reservado em cada página. */
    private final class Rodape extends PdfPageEventHelper {

        private PdfTemplate paginas;

        @Override
        public void onOpenDocument(PdfWriter escritor, Document d) {
            paginas = escritor.getDirectContent().createTemplate(40, 12);
        }

        @Override
        public void onEndPage(PdfWriter escritor, Document d) {
            String inicio = "Página " + escritor.getPageNumber() + " de ";
            float x = PageSize.A4.getWidth() - MARGEM - 24 - normal.getWidthPoint(inicio, 8);
            PdfContentByte pagina = escritor.getDirectContent();
            pagina.setColorFill(TINTA);
            texto(pagina, normal, 8, "Fluxo de Caixa", MARGEM, 28);
            texto(pagina, normal, 8, inicio, x, 28);
            pagina.addTemplate(paginas, x + normal.getWidthPoint(inicio, 8), 25);
        }

        @Override
        public void onCloseDocument(PdfWriter escritor, Document d) {
            paginas.setColorFill(TINTA);
            // Ao fechar, o número da página já é o seguinte ao da última.
            texto(paginas, normal, 8, String.valueOf(escritor.getPageNumber() - 1), 0, 3);
        }
    }
}
