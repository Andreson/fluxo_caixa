package br.com.fluxocaixa.reports.api;

import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import br.com.fluxocaixa.reports.IntegracaoBase;
import br.com.fluxocaixa.reports.MongoDeTeste;
import java.time.Instant;
import java.util.Date;
import java.util.UUID;
import org.bson.Document;
import org.bson.types.Decimal128;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.http.MediaType;

/** Cada teste usa uma empresa nova, o que dispensa limpar o banco e o cache. */
class DailyBalanceIT extends IntegracaoBase {

    private final UUID empresa = UUID.randomUUID();

    @Test
    void diaSemMovimentoRepeteOSaldoAnterior() throws Exception {
        controle(Instant.now());
        dia("2026-12-01", "0", "100.00", "130.00", "-30.00", 2);
        dia("2026-12-04", "-30.00", "50.00", "0", "20.00", 1);

        mvc.perform(saldo(gerente(empresa), "2026-12-01", "2026-12-04"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.freshness.status").value("ATUALIZADO"))
                .andExpect(jsonPath("$.freshness.timezone").value("America/Sao_Paulo"))
                .andExpect(jsonPath("$.filtered").value(false))
                .andExpect(jsonPath("$.items", hasSize(4)))
                .andExpect(jsonPath("$.items[0].opening_balance").value("0.00"))
                .andExpect(jsonPath("$.items[0].total_credits").value("100.00"))
                .andExpect(jsonPath("$.items[0].total_debits").value("130.00"))
                .andExpect(jsonPath("$.items[0].net").value("-30.00"))
                .andExpect(jsonPath("$.items[1].period_start").value("2026-12-02"))
                .andExpect(jsonPath("$.items[1].total_credits").value("0.00"))
                .andExpect(jsonPath("$.items[1].count").value(0))
                .andExpect(jsonPath("$.items[*].closing_balance", contains("-30.00", "-30.00", "-30.00", "20.00")));

        mvc.perform(saldo(gerente(empresa), "2026-12-02", "2026-12-03"))
                .andExpect(jsonPath("$.items[0].opening_balance").value("-30.00"));
    }

    @Test
    void naoMostraDadosDeOutraEmpresa() throws Exception {
        dia("2026-12-01", "0", "100.00", "0", "100.00", 1);

        mvc.perform(saldo(gerente(UUID.randomUUID()), "2026-12-01", "2026-12-01"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].closing_balance").value("0.00"));
    }

    @Test
    void semControleOuComAtrasoOSaldoEIncompleto() throws Exception {
        mvc.perform(saldo(gerente(empresa), "2026-12-01", "2026-12-01"))
                .andExpect(jsonPath("$.freshness.status").value("INCOMPLETO"))
                .andExpect(jsonPath("$.freshness.updated_until").value(nullValue()));

        Instant atrasado = Instant.parse("2026-12-01T12:00:00Z");
        controle(atrasado);
        mvc.perform(saldo(gerente(empresa), "2026-12-01", "2026-12-02"))
                .andExpect(jsonPath("$.freshness.status").value("INCOMPLETO"))
                .andExpect(jsonPath("$.freshness.updated_until").value(atrasado.toString()));
    }

    @Test
    void retroativoSinalizaSoOsDiasJaEncerrados() throws Exception {
        String id = UUID.randomUUID().toString();
        PROJECOES.insert(new Document("_id", id).append("empresaId", empresa.toString()).append("sequencia", 1L)
                .append("tipo", "SAIDA").append("valor", Decimal128.parse("9.90")).append("retroativo", true)
                .append("dataLancamento", "2026-12-02").append("dataRegistro", "2026-12-04")
                .append("criadoEm", Date.from(Instant.parse("2026-12-04T12:00:00Z"))), "extrato_lancamentos");

        mvc.perform(saldo(gerente(empresa), "2026-12-01", "2026-12-04"))
                .andExpect(jsonPath("$.items[*].changed_after_close", contains(false, true, true, false)))
                .andExpect(jsonPath("$.items[2].late_transactions[0].id").value(id))
                .andExpect(jsonPath("$.items[2].late_transactions[0].amount").value("9.90"));
    }

    @ParameterizedTest
    @CsvSource({"2026-12-02,2026-12-01", "2026-01-01,2026-04-01", "ontem,2026-12-01"})
    void recusaPeriodoInvalido(String inicio, String fim) throws Exception {
        mvc.perform(saldo(gerente(empresa), inicio, fim))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON));
    }

    @Test
    void aceita90DiasERecusaFiltroAindaNaoSuportado() throws Exception {
        mvc.perform(saldo(gerente(empresa), "2026-01-01", "2026-03-31"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.items", hasSize(90)));
        mvc.perform(saldo(gerente(empresa), "2026-01-01", "2026-01-02").param("type", "ENTRADA"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void respondeDoCacheMesmoComOMongoForaDoArENuncaMostraZero() throws Exception {
        controle(Instant.now());
        dia("2026-12-01", "0", "100.00", "0", "100.00", 1);
        String token = gerente(empresa);
        mvc.perform(saldo(token, "2026-12-01", "2026-12-01")).andExpect(status().isOk());

        pausar(MongoDeTeste.CONTAINER);
        try {
            mvc.perform(saldo(token, "2026-12-01", "2026-12-01"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.items[0].closing_balance").value("100.00"));
            mvc.perform(saldo(token, "2026-12-01", "2026-12-02"))
                    .andExpect(status().isServiceUnavailable())
                    .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
                    .andExpect(jsonPath("$.items").doesNotExist());
        } finally {
            retomar(MongoDeTeste.CONTAINER);
        }
    }

    @Test
    void semRedisConsultaOMongo() throws Exception {
        dia("2026-12-01", "0", "100.00", "0", "100.00", 1);
        pausar(REDIS);
        try {
            mvc.perform(saldo(gerente(empresa), "2026-12-01", "2026-12-01"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.items[0].closing_balance").value("100.00"));
        } finally {
            retomar(REDIS);
        }
    }

    private void controle(Instant atualizadoAte) {
        PROJECOES.save(new Document("_id", empresa.toString()).append("fusoHorario", "America/Sao_Paulo")
                .append("atualizadoAte", Date.from(atualizadoAte)), "controle_consolidacao");
    }

    private void dia(String data, String abertura, String entradas, String saidas, String fechamento, long qtd) {
        PROJECOES.insert(new Document("_id", empresa + "#" + data)
                .append("empresaId", empresa.toString()).append("dataReferencia", data)
                .append("saldoAbertura", Decimal128.parse(abertura)).append("totalEntradas", Decimal128.parse(entradas))
                .append("totalSaidas", Decimal128.parse(saidas)).append("saldoFechamento", Decimal128.parse(fechamento))
                .append("quantidadeLancamentos", qtd), "saldo_diario_consolidado");
    }
}
