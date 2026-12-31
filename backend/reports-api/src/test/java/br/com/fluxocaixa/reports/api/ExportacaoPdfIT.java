package br.com.fluxocaixa.reports.api;

import static br.com.fluxocaixa.reports.api.Lancamentos.COMPRAS;
import static br.com.fluxocaixa.reports.api.Lancamentos.VENDAS;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.nullValue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doReturn;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import br.com.fluxocaixa.reports.IntegracaoBase;
import br.com.fluxocaixa.reports.application.usecases.ProcessarExportacoes;
import br.com.fluxocaixa.reports.infrastructure.mongo.repositories.JobExportacaoRepository;
import br.com.fluxocaixa.reports.infrastructure.mongo.repositories.ProjecoesLeituraRepository;
import br.com.fluxocaixa.reports.infrastructure.storage.ArquivoStorage;
import java.io.IOException;
import java.math.BigDecimal;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.stream.IntStream;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;
import org.bson.Document;
import org.bson.types.Decimal128;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.ResultActions;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

class ExportacaoPdfIT extends IntegracaoBase {

    private static final String PERIODO = "\"start_date\":\"2026-12-01\",\"end_date\":\"2026-12-31\"";
    private static final String PDF = ",\"format\":\"PDF\"";

    private final HttpClient navegador = HttpClient.newHttpClient();
    private final UUID empresa = UUID.randomUUID();
    private final Lancamentos dados = new Lancamentos(PROJECOES, empresa);

    @Autowired
    private ProcessarExportacoes processar;

    @Autowired
    private JobExportacaoRepository jobs;

    @Autowired
    private ArquivoStorage arquivos;

    @Autowired
    private MongoTemplate mongo;

    @MockitoSpyBean
    private Clock relogio;

    @MockitoSpyBean
    private ProjecoesLeituraRepository projecoes;

    @BeforeEach
    void esvaziarFila() {
        while (processar.processarProximo()) {
            // Restos de outros testes.
        }
    }

    @Test
    void geraEBaixaPeloLinkSemLogin() throws Exception {
        PROJECOES.upsert(Query.query(Criteria.where("_id").is(empresa.toString())),
                Update.update("razaoSocial", "Padaria São João"), "controle_consolidacao");
        dados.gravar("2026-12-02", "2026-12-02", "ENTRADA", VENDAS, "PIX", "100.00", "Venda à vista");
        dados.gravar("2026-12-03", "2026-12-03", "SAIDA", COMPRAS, "PIX", "30.50", "Farinha");
        String job = solicitar(PDF);
        link(job, gerente(empresa)).andExpect(status().isConflict());
        processar.processarProximo();

        consultar(job).andExpect(jsonPath("$.status").value("CONCLUIDA")).andExpect(jsonPath("$.format").value("PDF"))
                .andExpect(jsonPath("$.download_path").value(nullValue()));
        HttpResponse<byte[]> r = abrir(obter(job).get("url").asString());

        assertThat(r.statusCode()).isEqualTo(200);
        assertThat(r.headers().firstValue("Content-Type")).hasValue("application/pdf");
        assertThat(r.headers().firstValue("Cache-Control")).hasValue("no-store");
        assertThat(r.headers().firstValue("Content-Disposition"))
                .hasValue("attachment; filename=\"extrato-2026-12-01-a-2026-12-31.pdf\"");
        assertThat(texto(r.body())).contains("Padaria São João", "Venda à vista", "Farinha", "R$ 69,50");
        assertThat(auditoria()).containsExactly("EXPORTACAO_SOLICITADA", "EXPORTACAO_LINK_OBTIDO");
    }

    @Test
    void osMesmosFiltrosTrazemOsMesmosLancamentosDoCsv() throws Exception {
        for (int i = 1; i <= 60; i++) {
            dados.gravar("2026-12-%02d".formatted(1 + i % 28), "2026-12-28", i % 3 == 0 ? "SAIDA" : "ENTRADA",
                    i % 2 == 0 ? VENDAS : COMPRAS, "PIX", i + ".37", "item-" + i + ";");
        }
        for (String filtro : List.of("", ",\"type\":\"SAIDA\"",
                ",\"category_id\":\"" + VENDAS + "\",\"payment_method_code\":\"PIX\"")) {
            String csv = solicitar(filtro);
            String pdf = solicitar(filtro + PDF);
            processar.processarProximo();
            processar.processarProximo();
            List<String[]> linhas = mvc.perform(get("/v1/reports/export/" + csv + "/download")
                            .header("Authorization", "Bearer " + gerente(empresa))).andReturn().getResponse()
                    .getContentAsString(StandardCharsets.UTF_8).lines().skip(1)
                    .map(l -> l.replace("item-", "item_").replaceFirst(";\"(item_\\d+);\"", ";$1").split(";")).toList();
            String texto = texto(abrir(obter(pdf).get("url").asString()).body());

            assertThat(linhas).isNotEmpty();
            assertThat(texto.split("item-", -1)).hasSize(linhas.size() + 1);
            assertThat(linhas).allMatch(l -> texto.contains(l[4].replace('_', '-') + ";"));
            BigDecimal soma = linhas.stream().map(l -> new BigDecimal(l[5].replace(',', '.')))
                    .reduce(BigDecimal.ZERO, BigDecimal::add);
            assertThat(texto).contains("R$ " + new java.text.DecimalFormat("#,##0.00",
                    java.text.DecimalFormatSymbols.getInstance(java.util.Locale.of("pt", "BR"))).format(soma));
        }
        String filtrado = solicitar(",\"category_id\":\"" + VENDAS + "\"" + PDF);
        processar.processarProximo();
        assertThat(texto(abrir(obter(filtrado).get("url").asString()).body())).contains("Filtros: categoria Vendas");
    }

    @Test
    void pedirOLinkDeNovoNaoProrrogaOPrazo() throws Exception {
        String job = solicitar(PDF);
        processar.processarProximo();
        String vencimento = obter(job).get("expires_at").asString();
        doReturn(Instant.now().plus(Duration.ofMinutes(10))).when(relogio).instant();

        JsonNode novo = obter(job);

        assertThat(novo.get("expires_at").asString()).isEqualTo(vencimento);
        assertThat(validade(novo.get("url").asString())).isBetween(280, 300);
    }

    @Test
    void depoisDoPrazoOLinkENovosPedidosSaoRecusados() throws Exception {
        String job = solicitar(PDF);
        processar.processarProximo();
        String chave = jobs.buscar(empresa, UUID.fromString(job)).orElseThrow().chaveArquivo();
        // Faltando dois segundos, o endereço só pode valer dois segundos.
        Instant fim = Instant.parse(obter(job).get("expires_at").asString());
        doReturn(fim.minusSeconds(2)).when(relogio).instant();
        String url = obter(job).get("url").asString();
        assertThat(validade(url)).isLessThanOrEqualTo(2);
        assertThat(abrir(url).statusCode()).isEqualTo(200);
        Thread.sleep(3_500);
        assertThat(abrir(url).statusCode()).isEqualTo(403);

        doReturn(fim.minusMillis(500)).when(relogio).instant();
        link(job, gerente(empresa)).andExpect(status().isGone());
        doReturn(fim).when(relogio).instant();
        link(job, gerente(empresa)).andExpect(status().isGone());
        consultar(job).andExpect(jsonPath("$.status").value("EXPIRADA"));
        processar.apagarVencidas();
        assertThat(abrir(arquivos.assinarLeitura(chave, "x.pdf", Duration.ofMinutes(1)).toString()).statusCode())
                .isEqualTo(404);
    }

    @Test
    void oLinkSoLeOProprioArquivo() throws Exception {
        String job = solicitar(PDF);
        String outro = solicitar(PDF);
        processar.processarProximo();
        processar.processarProximo();
        String url = obter(job).get("url").asString();

        assertThat(abrir(url.replace(job, outro)).statusCode()).isEqualTo(403);
        assertThat(abrir(url.substring(0, url.indexOf('?'))).statusCode()).isEqualTo(403);
        assertThat(abrir(url.replaceFirst("X-Amz-Expires=\\d+", "X-Amz-Expires=86400")).statusCode()).isEqualTo(403);
        for (String metodo : List.of("PUT", "DELETE")) {
            assertThat(navegador.send(HttpRequest.newBuilder(URI.create(url))
                    .method(metodo, HttpRequest.BodyPublishers.ofString("x")).build(),
                    HttpResponse.BodyHandlers.discarding()).statusCode()).as(metodo).isEqualTo(403);
        }
        assertThat(abrir(url).statusCode()).isEqualTo(200);
    }

    @Test
    void soOGerenteDaEmpresaObtemOLinkECadaFormatoTemASuaSaida() throws Exception {
        String pdf = solicitar(PDF);
        String csv = solicitar("");
        processar.processarProximo();
        processar.processarProximo();

        link(pdf, token("op", empresa, "OPERADOR")).andExpect(status().isForbidden());
        link(pdf, gerente(UUID.randomUUID())).andExpect(status().isNotFound());
        link(csv, gerente(empresa)).andExpect(status().isNotFound());
        mvc.perform(get("/v1/reports/export/" + pdf + "/download").header("Authorization", "Bearer " + gerente(empresa)))
                .andExpect(status().isNotFound());
        link(pdf, gerente(empresa)).andExpect(status().isOk()).andExpect(header().string("Cache-Control", "no-store"));
    }

    @Test
    void falhaNoPdfNaoDeixaArquivoNemAfetaOCsv() throws Exception {
        String pdf = solicitar(PDF);
        org.mockito.Mockito.doThrow(new IllegalStateException("erro")).when(projecoes)
                .percorrerExtrato(any(), any(), any(), any(), any());
        processar.processarProximo();
        org.mockito.Mockito.reset(projecoes);
        String chave = jobs.buscar(empresa, UUID.fromString(pdf)).orElseThrow().chaveArquivo();

        consultar(pdf).andExpect(jsonPath("$.status").value("FALHOU"));
        link(pdf, gerente(empresa)).andExpect(status().isConflict());
        assertThat(abrir(arquivos.assinarLeitura(chave, "x.pdf", Duration.ofMinutes(1)).toString()).statusCode())
                .isEqualTo(404);
        String csv = solicitar("");
        processar.processarProximo();
        consultar(csv).andExpect(jsonPath("$.status").value("CONCLUIDA"));
    }

    @Test
    void jobAnteriorAoPdfContinuaSendoCsv() throws Exception {
        String job = solicitar("");
        mongo.updateFirst(Query.query(Criteria.where("_id").is(job)), new Update().unset("formato"), "jobs_exportacao");
        processar.processarProximo();

        consultar(job).andExpect(jsonPath("$.format").value("CSV")).andExpect(jsonPath("$.status").value("CONCLUIDA"));
        assertThat(jobs.buscar(empresa, UUID.fromString(job)).orElseThrow().chaveArquivo()).endsWith(".csv");
    }

    @Test
    void recusaFormatoDesconhecido() throws Exception {
        pedir(",\"format\":\"XLSX\"").andExpect(status().isBadRequest());
    }

    /** SC-002: 95% em até 60 s. O limite menor aqui denuncia uma regressão antes de ela chegar ao usuário. */
    @Test
    void cincoMilLancamentosFicamProntosEmMenosDe20SegundosEm95PorCentoDasVezes() throws Exception {
        PROJECOES.insert(IntStream.range(0, 5_000).mapToObj(i -> new Document("_id", UUID.randomUUID().toString())
                .append("empresaId", empresa.toString()).append("sequencia", (long) i)
                .append("categoria", new Document("id", VENDAS.toString()).append("nome", "Vendas"))
                .append("meioPagamento", new Document("codigo", "PIX").append("descricao", "PIX"))
                .append("tipo", "ENTRADA").append("status", "LIQUIDADO").append("descricao", "Venda número " + i)
                .append("valor", Decimal128.parse("0.10")).append("dataLancamento", "2026-12-10")
                .append("criadoEm", java.util.Date.from(Instant.parse("2026-12-10T12:00:00Z")))
                .append("criadoPor", "operador.a")).toList(), "extrato_lancamentos");
        List<Long> tempos = new ArrayList<>();
        String job = null;
        for (int i = 0; i < 20; i++) {
            job = solicitar(PDF);
            Instant inicio = Instant.now();
            processar.processarProximo();
            tempos.add(Duration.between(inicio, Instant.now()).toMillis());
        }
        tempos.sort(null);

        assertThat(texto(abrir(obter(job).get("url").asString()).body())).contains("R$ 500,00", "Venda número 4999");
        assertThat(tempos.get(18)).as("19 de 20 gerações").isLessThan(20_000);
        System.out.println("PDF de 5.000 lançamentos, 20 gerações: mediana " + tempos.get(9) + " ms, 95% em até "
                + tempos.get(18) + " ms, pior " + tempos.get(19) + " ms");
    }

    private String solicitar(String extra) throws Exception {
        return JsonMapper.shared().readTree(pedir(extra).andExpect(status().isAccepted()).andReturn().getResponse()
                .getContentAsString()).get("job_id").asString();
    }

    private ResultActions pedir(String extra) throws Exception {
        return mvc.perform(post("/v1/reports/export").header("Authorization", "Bearer " + gerente(empresa))
                .contentType(MediaType.APPLICATION_JSON).content("{" + PERIODO + extra + "}"));
    }

    private ResultActions consultar(String job) throws Exception {
        return mvc.perform(get("/v1/reports/export/" + job).header("Authorization", "Bearer " + gerente(empresa)));
    }

    private ResultActions link(String job, String token) throws Exception {
        return mvc.perform(post("/v1/reports/export/" + job + "/download-link").header("Authorization", "Bearer " + token));
    }

    private JsonNode obter(String job) throws Exception {
        return JsonMapper.shared().readTree(link(job, gerente(empresa)).andExpect(status().isOk()).andReturn()
                .getResponse().getContentAsString());
    }

    private HttpResponse<byte[]> abrir(String url) throws IOException, InterruptedException {
        return navegador.send(HttpRequest.newBuilder(URI.create(url)).build(), HttpResponse.BodyHandlers.ofByteArray());
    }

    private static int validade(String url) {
        return Integer.parseInt(url.replaceFirst(".*X-Amz-Expires=(\\d+).*", "$1"));
    }

    private static String texto(byte[] pdf) throws IOException {
        try (PDDocument d = Loader.loadPDF(pdf)) {
            PDFTextStripper leitor = new PDFTextStripper();
            leitor.setSortByPosition(true);
            return leitor.getText(d);
        }
    }

    private List<String> auditoria() {
        return mongo.find(Query.query(Criteria.where("empresaId").is(empresa.toString())), Document.class,
                "auditoria_leitura").stream().map(d -> d.getString("acao")).toList();
    }
}
