package br.com.fluxocaixa.reports.api;

import static br.com.fluxocaixa.reports.api.Lancamentos.COMPRAS;
import static br.com.fluxocaixa.reports.api.Lancamentos.VENDAS;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.nullValue;
import static org.mockito.Mockito.doReturn;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import br.com.fluxocaixa.reports.IntegracaoBase;
import br.com.fluxocaixa.reports.application.usecases.ProcessarExportacoes;
import br.com.fluxocaixa.reports.infrastructure.mongo.repositories.JobExportacaoRepository;
import br.com.fluxocaixa.reports.infrastructure.storage.ArquivoStorage;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;
import org.bson.Document;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.ResultActions;
import software.amazon.awssdk.services.s3.model.NoSuchKeyException;
import tools.jackson.databind.json.JsonMapper;

class ExportacaoIT extends IntegracaoBase {

    private static final String PERIODO = "\"start_date\":\"2026-12-01\",\"end_date\":\"2026-12-31\"";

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

    /** Cada teste controla o único job pendente. */
    @BeforeEach
    void esvaziarFila() {
        while (processar.processarProximo()) {
            // Restos de outros testes.
        }
    }

    @Test
    void solicitaAcompanhaEBaixa() throws Exception {
        dados.gravar("2026-12-02", "2026-12-02", "ENTRADA", VENDAS, "PIX", "100.00", "Venda à vista");
        dados.gravar("2026-12-01", "2026-12-01", "SAIDA", COMPRAS, "PIX", "30.50", "=1+1");
        dados.gravar("2026-11-30", "2026-11-30", "SAIDA", COMPRAS, "PIX", "1.00", "fora do período");

        String job = solicitar("");
        consultar(job).andExpect(jsonPath("$.status").value("PENDENTE"))
                .andExpect(jsonPath("$.download_path").value(nullValue()));
        baixar(job).andExpect(status().isConflict());

        assertThat(processar.processarProximo()).isTrue();

        consultar(job).andExpect(jsonPath("$.status").value("CONCLUIDA"))
                .andExpect(jsonPath("$.download_path").value("/v1/reports/export/" + job + "/download"))
                .andExpect(jsonPath("$.expires_at").isNotEmpty());
        String csv = baixar(job).andExpect(status().isOk())
                .andExpect(header().string("Content-Type", containsString("text/csv")))
                .andExpect(header().string("Content-Disposition", containsString("attachment")))
                .andExpect(header().string("Cache-Control", "no-store"))
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        assertThat(csv.split("\r\n")).hasSize(3);
        assertThat(csv.split("\r\n")[1]).startsWith("2026-12-01;SAIDA;\"Compras\";\"PIX\";\"'=1+1\";-30,50;");
        assertThat(csv.split("\r\n")[2]).contains("\"Venda à vista\";100,00;LIQUIDADO;2026-12-02T09:00;");
        assertThat(auditoria()).containsExactly("EXPORTACAO_SOLICITADA", "EXPORTACAO_BAIXADA");
    }

    @Test
    void aplicaFiltrosEPeriodoVazioTemSoOCabecalho() throws Exception {
        dados.gravar("2026-12-02", "2026-12-02", "ENTRADA", VENDAS, "PIX", "100.00", null);
        dados.gravar("2026-12-02", "2026-12-02", "ENTRADA", VENDAS, "DINHEIRO", "7.00", null);
        String filtrado = solicitar(",\"type\":\"ENTRADA\",\"category_id\":\"" + VENDAS
                + "\",\"payment_method_code\":\"PIX\"");
        String vazio = solicitar(",\"type\":\"SAIDA\"");
        processar.processarProximo();
        processar.processarProximo();

        assertThat(conteudo(filtrado).split("\r\n")).hasSize(2);
        assertThat(conteudo(vazio).split("\r\n")).hasSize(1);
    }

    @Test
    void depoisDe15MinutosExpiraEOArquivoEApagado() throws Exception {
        String job = solicitar("");
        processar.processarProximo();
        String chave = jobs.buscar(empresa, UUID.fromString(job)).orElseThrow().chaveArquivo();
        doReturn(Instant.now().plus(Duration.ofMinutes(15)).plusSeconds(1)).when(relogio).instant();

        consultar(job).andExpect(jsonPath("$.status").value("EXPIRADA"));
        baixar(job).andExpect(status().isGone());
        processar.apagarVencidas();

        assertThat(jobs.buscar(empresa, UUID.fromString(job)).orElseThrow().status().name()).isEqualTo("EXPIRADA");
        assertThatThrownBy(() -> arquivos.abrir(chave))
                .isInstanceOf(NoSuchKeyException.class);
    }

    @Test
    void outraInstanciaRetomaOJobInterrompidoEAAntigaNaoOConclui() throws Exception {
        String job = solicitar("");
        Instant agora = Instant.now().truncatedTo(ChronoUnit.MILLIS);
        var antiga = jobs.reservar(agora.minusSeconds(400), agora.minusSeconds(100)).orElseThrow();

        assertThat(processar.processarProximo()).isTrue();

        consultar(job).andExpect(jsonPath("$.status").value("CONCLUIDA"));
        assertThat(jobs.concluir(antiga, null, agora, agora)).isFalse();
        jobs.falhar(antiga);
        consultar(job).andExpect(jsonPath("$.status").value("CONCLUIDA"));
    }

    @Test
    void jobReservadoNaoEEntregueAOutraInstancia() throws Exception {
        solicitar("");
        Instant agora = Instant.now();
        assertThat(jobs.reservar(agora, agora.plusSeconds(300))).isPresent();

        assertThat(jobs.reservar(agora, agora.plusSeconds(300))).isEmpty();
        // Libera a fila para os próximos testes.
        assertThat(jobs.reservar(agora.plusSeconds(301), agora.plusSeconds(1))).isPresent();
    }

    @Test
    void falhaNoArmazenamentoNaoDeixaArquivoEPermiteNovoPedido() throws Exception {
        String job = solicitar("");
        pausar(MINIO);
        try {
            processar.processarProximo();
        } finally {
            retomar(MINIO);
        }

        consultar(job).andExpect(jsonPath("$.status").value("FALHOU"));
        baixar(job).andExpect(status().isConflict());
        String novo = solicitar("");
        processar.processarProximo();
        consultar(novo).andExpect(jsonPath("$.status").value("CONCLUIDA"));
    }

    @Test
    void outraEmpresaRecebe404EOperador403() throws Exception {
        String job = solicitar("");
        processar.processarProximo();
        for (String rota : new String[] {"/v1/reports/export/" + job, "/v1/reports/export/" + job + "/download"}) {
            mvc.perform(get(rota).header("Authorization", "Bearer " + gerente(UUID.randomUUID())))
                    .andExpect(status().isNotFound());
            mvc.perform(get(rota).header("Authorization", "Bearer " + token("op", empresa, "OPERADOR")))
                    .andExpect(status().isForbidden());
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {
        "{}", "{\"start_date\":\"2026-12-31\",\"end_date\":\"2026-12-01\"}",
        "{\"start_date\":\"2026-01-01\",\"end_date\":\"2026-12-01\"}",
        "{" + PERIODO + ",\"type\":\"OUTRO\"}", "{" + PERIODO + ",\"payment_method_code\":\"../x\"}",
        "{" + PERIODO + ",\"payment_method_id\":\"PIX\"}"})
    void recusaPedidoInvalido(String corpo) throws Exception {
        pedir(corpo).andExpect(status().isBadRequest());
    }

    private String solicitar(String filtros) throws Exception {
        MockHttpServletResponse r = pedir("{" + PERIODO + filtros + "}").andExpect(status().isAccepted())
                .andReturn().getResponse();
        String id = JsonMapper.shared().readTree(r.getContentAsString()).get("job_id").asString();
        assertThat(r.getHeader("Location")).endsWith("/v1/reports/export/" + id);
        return id;
    }

    private ResultActions pedir(String corpo) throws Exception {
        return mvc.perform(post("/v1/reports/export").header("Authorization", "Bearer " + gerente(empresa))
                .contentType(MediaType.APPLICATION_JSON).content(corpo));
    }

    private ResultActions consultar(String job) throws Exception {
        return mvc.perform(get("/v1/reports/export/" + job).header("Authorization", "Bearer " + gerente(empresa)));
    }

    private ResultActions baixar(String job) throws Exception {
        return mvc.perform(get("/v1/reports/export/" + job + "/download")
                .header("Authorization", "Bearer " + gerente(empresa)));
    }

    private String conteudo(String job) throws Exception {
        return baixar(job).andExpect(status().isOk()).andReturn().getResponse()
                .getContentAsString(StandardCharsets.UTF_8);
    }

    private List<String> auditoria() {
        return mongo.find(Query.query(Criteria.where("empresaId").is(empresa.toString())), Document.class,
                "auditoria_leitura").stream().map(d -> d.getString("acao")).toList();
    }
}
