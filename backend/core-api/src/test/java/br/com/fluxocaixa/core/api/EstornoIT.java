package br.com.fluxocaixa.core.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import br.com.fluxocaixa.core.IntegracaoBase;
import com.jayway.jsonpath.JsonPath;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;

class EstornoIT extends IntegracaoBase {

    private final String gerente = token("gerente.a", EMPRESA_A, "GERENTE");
    private String original;

    @BeforeEach
    void registrarOriginal() throws Exception {
        original = id(mvc.perform(registrar(operadorA(), novaChave(),
                corpo("80.00", CATEGORIA_A, hoje().minusDays(1)))).andExpect(status().isCreated()));
    }

    @Test
    void criaOInversoHojeEMarcaSoASituacaoDoOriginal() throws Exception {
        String estorno = id(estornar(gerente, novaChave(), original, "Valor errado")
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.type").value("SAIDA"))
                .andExpect(jsonPath("$.status").value("LIQUIDADO"))
                .andExpect(jsonPath("$.amount").value("80.00"))
                .andExpect(jsonPath("$.transaction_date").value(hoje().toString()))
                .andExpect(jsonPath("$.reversal_of_id").value(original))
                .andExpect(jsonPath("$.reversal_reason").value("Valor errado"))
                .andExpect(jsonPath("$.created_by").value("gerente.a")));

        assertThat(banco().sql("SELECT status, tipo, valor::text AS valor, data_lancamento::text AS data"
                        + " FROM lancamento_caixa WHERE id = ?::uuid").param(original).query().singleRow())
                .containsEntry("status", "ESTORNADO").containsEntry("tipo", "ENTRADA")
                .containsEntry("valor", "80.00").containsEntry("data", hoje().minusDays(1).toString());
        assertThat(banco().sql("SELECT event_type || ' ' || (payload ->> 'estornoDeId') FROM outbox_event"
                        + " WHERE aggregate_id = ?::uuid").param(estorno).query(String.class).single())
                .isEqualTo("TransactionReversed " + original);
        assertThat(banco().sql("SELECT acao FROM log_auditoria WHERE entidade_id = ?::uuid")
                .param(estorno).query(String.class).list()).containsExactly("ESTORNO");
    }

    @Test
    void repeticaoDevolveOMesmoEstornoEChaveComOutrosDadosConflita() throws Exception {
        String chave = novaChave();
        String estorno = id(estornar(gerente, chave, original, "Erro").andExpect(status().isCreated()));

        assertThat(id(estornar(gerente, chave, original, "Erro").andExpect(status().isOk()))).isEqualTo(estorno);
        estornar(gerente, chave, original, "Outro motivo").andExpect(status().isConflict())
                .andExpect(jsonPath("$.type").value("urn:fluxo-caixa:problema:chave-reutilizada"));
        mvc.perform(registrar(gerente, chave, corpo("80.00", CATEGORIA_A))).andExpect(status().isConflict());
    }

    @Test
    void recusaSegundoEstornoEEstornoDeEstorno() throws Exception {
        String estorno = id(estornar(gerente, novaChave(), original, "Erro").andExpect(status().isCreated()));

        for (String alvo : List.of(original, estorno)) {
            estornar(gerente, novaChave(), alvo, "Erro").andExpect(status().isConflict())
                    .andExpect(jsonPath("$.type").value("urn:fluxo-caixa:problema:estorno-recusado"));
        }
    }

    @Test
    void operadorRecebe403EFicaNaAuditoria() throws Exception {
        String operador = "operador-" + UUID.randomUUID();

        estornar(token(operador, EMPRESA_A, "OPERADOR"), novaChave(), original, "Erro")
                .andExpect(status().isForbidden());

        assertThat(banco().sql("SELECT acao FROM log_auditoria WHERE executado_por = ?")
                .param(operador).query(String.class).list()).containsExactly("ACESSO_NEGADO");
        assertThat(estornosDoOriginal()).isZero();
    }

    @Test
    void lancamentoInexistenteOuDeOutraEmpresaRecebe404() throws Exception {
        estornar(token("gerente.b", EMPRESA_B, "GERENTE"), novaChave(), original, "Erro")
                .andExpect(status().isNotFound());
        estornar(gerente, novaChave(), UUID.randomUUID().toString(), "Erro").andExpect(status().isNotFound());
        assertThat(estornosDoOriginal()).isZero();
    }

    @Test
    void motivoEIdentificadorInvalidosRecebem400() throws Exception {
        estornar(gerente, novaChave(), original, " ").andExpect(status().isBadRequest());
        estornar(gerente, novaChave(), original, "x".repeat(201)).andExpect(status().isBadRequest());
        estornar(gerente, novaChave(), "abc", "Erro").andExpect(status().isBadRequest());
    }

    @Test
    void categoriaInativadaNaoImpedeOEstorno() throws Exception {
        UUID categoria = UUID.randomUUID();
        banco().sql("INSERT INTO categoria (id, empresa_id, nome) VALUES (?, ?, ?)")
                .params(categoria, EMPRESA_A, "Cat " + categoria).update();
        String lancamento = id(mvc.perform(registrar(gerente, novaChave(), corpo("5.00", categoria))));
        mvc.perform(post("/v1/categories/{id}/deactivate", categoria).header("Authorization", "Bearer " + gerente))
                .andExpect(status().isNoContent());

        estornar(gerente, novaChave(), lancamento, "Erro").andExpect(status().isCreated());
    }

    @Test
    void gerentesSimultaneosGeramUmSoEstorno() throws Exception {
        Callable<Integer> envio = () -> estornar(gerente, novaChave(), original, "Erro")
                .andReturn().getResponse().getStatus();
        List<Integer> codigos = new ArrayList<>();
        try (ExecutorService executor = Executors.newFixedThreadPool(6)) {
            for (Future<Integer> f : executor.invokeAll(List.of(envio, envio, envio, envio, envio, envio))) {
                codigos.add(f.get());
            }
        }

        assertThat(codigos).containsOnlyOnce(201).containsOnly(201, 409);
        assertThat(estornosDoOriginal()).isEqualTo(1);
    }

    private ResultActions estornar(String token, String chave, String id, String motivo) throws Exception {
        return mvc.perform(post("/v1/transactions/{id}/reverse", id)
                .header("Authorization", "Bearer " + token).header("Idempotency-Key", chave)
                .contentType(MediaType.APPLICATION_JSON).content("{\"reason\":\"%s\"}".formatted(motivo)));
    }

    private long estornosDoOriginal() {
        return banco().sql("SELECT count(*) FROM lancamento_caixa WHERE estorno_de_id = ?::uuid")
                .param(original).query(Long.class).single();
    }

    private static String id(ResultActions resposta) throws Exception {
        return JsonPath.read(resposta.andReturn().getResponse().getContentAsString(), "$.id");
    }
}
