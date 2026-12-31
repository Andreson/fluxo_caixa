package br.com.fluxocaixa.core.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import br.com.fluxocaixa.core.IntegracaoBase;
import br.com.fluxocaixa.core.infrastructure.audit.AuditoriaWriter;
import br.com.fluxocaixa.events.TransactionEvent;
import com.jayway.jsonpath.JsonPath;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.stream.LongStream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import tools.jackson.databind.json.JsonMapper;

@ExtendWith(OutputCaptureExtension.class)
class RegistrarLancamentoIT extends IntegracaoBase {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    @MockitoSpyBean
    private AuditoriaWriter auditoria;

    @Test
    void gravaLancamentoEventoEAuditoria() throws Exception {
        String traceparent = "00-4bf92f3577b34da6a3ce929d0e0e4736-00f067aa0ba902b7-01";
        String resposta = mvc.perform(registrar(operadorA(), novaChave(), corpo("123.4", CATEGORIA_A))
                        .header("X-Correlation-Id", "corr-1").header("traceparent", traceparent))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        UUID id = UUID.fromString(JsonPath.read(resposta, "$.id"));

        var linha = banco().sql("""
                SELECT o.payload::text AS payload, o.status, o.correlation_id, o.traceparent, o.sequencia,
                       l.sequencia AS sequencia_lancamento
                FROM outbox_event o JOIN lancamento_caixa l ON l.id = o.aggregate_id WHERE l.id = ?""")
                .param(id).query().singleRow();
        assertThat(linha).containsEntry("status", "PENDING").containsEntry("correlation_id", "corr-1")
                .containsEntry("traceparent", traceparent)
                .containsEntry("sequencia", linha.get("sequencia_lancamento"));

        TransactionEvent evento = JSON.readValue((String) linha.get("payload"), TransactionEvent.class);
        assertThat(evento.eventType()).isEqualTo(TransactionEvent.RECORDED);
        assertThat(evento.lancamentoId()).isEqualTo(id);
        assertThat(evento.valor()).isEqualTo("123.40");
        assertThat(evento.categoria().nome()).isEqualTo("Vendas");
        assertThat(evento.meioPagamento().codigo()).isEqualTo("PIX");
        assertThat(evento.fusoHorario()).isEqualTo("America/Sao_Paulo");
        assertThat(evento.correlationId()).isEqualTo("corr-1");

        assertThat(banco().sql("SELECT acao FROM log_auditoria WHERE entidade_id = ?")
                .param(id).query(String.class).list()).containsExactly("REGISTRO");
    }

    @Test
    void falhaAposGravarDesfazTudoSemVazarDadosNoLog(CapturedOutput saida) throws Exception {
        long sequencia = ultimaSequencia();
        String chave = novaChave();
        doThrow(new IllegalStateException("987.65 Venda de teste"))
                .when(auditoria).lancamentoRegistrado(any(), any(), any());

        mvc.perform(registrar(operadorA(), chave, corpo("987.65", CATEGORIA_A)))
                .andExpect(status().isInternalServerError());

        assertThat(banco().sql("SELECT count(*) FROM lancamento_caixa WHERE chave_idempotencia = ?")
                .param(chave).query(Long.class).single()).isZero();
        assertThat(ultimaSequencia()).isEqualTo(sequencia);
        assertThat(saida).contains("Erro inesperado").doesNotContain("987.65").doesNotContain("Venda de teste");
    }

    @Test
    void sequenciaNaoTemBuracosSobConcorrencia() throws Exception {
        long inicio = ultimaSequencia();
        Callable<Integer> valido = () -> mvc.perform(registrar(operadorA(), novaChave(), corpo("1.00", CATEGORIA_A)))
                .andReturn().getResponse().getStatus();
        Callable<Integer> recusado = () -> mvc.perform(
                registrar(operadorA(), novaChave(), corpo("1.00", CATEGORIA_INATIVA))).andReturn().getResponse().getStatus();
        List<Callable<Integer>> envios = new ArrayList<>();
        for (int i = 0; i < 20; i++) {
            envios.add(valido);
            envios.add(recusado);
        }
        List<Integer> codigos = new ArrayList<>();
        try (ExecutorService executor = Executors.newFixedThreadPool(10)) {
            for (Future<Integer> f : executor.invokeAll(envios)) {
                codigos.add(f.get());
            }
        }

        assertThat(codigos).filteredOn(c -> c == 201).hasSize(20);
        assertThat(codigos).filteredOn(c -> c == 422).hasSize(20);
        assertThat(banco().sql("""
                SELECT sequencia FROM outbox_event WHERE empresa_id = ? AND sequencia > ? ORDER BY sequencia""")
                .params(EMPRESA_A, inicio).query(Long.class).list())
                .containsExactlyElementsOf(LongStream.rangeClosed(inicio + 1, inicio + 20).boxed().toList());
        assertThat(ultimaSequencia()).isEqualTo(inicio + 20);
    }

    private static long ultimaSequencia() {
        return banco().sql("SELECT ultima_sequencia FROM empresa_sequencia WHERE empresa_id = ?")
                .param(EMPRESA_A).query(Long.class).single();
    }
}
