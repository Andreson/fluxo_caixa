package br.com.fluxocaixa.consolidation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.data.mongodb.core.query.Criteria.where;
import static org.springframework.data.mongodb.core.query.Query.query;

import br.com.fluxocaixa.consolidation.application.usecases.ConsolidarLancamento;
import br.com.fluxocaixa.consolidation.application.usecases.ProcessarHeartbeat;
import br.com.fluxocaixa.events.ConsolidationHeartbeat;
import br.com.fluxocaixa.events.TransactionEvent;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Random;
import java.util.TreeMap;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.bson.Document;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;

class ConsolidacaoIT extends ConsolidacaoBase {

    @Autowired
    private ConsolidarLancamento consolidar;

    @Autowired
    private ProcessarHeartbeat heartbeat;

    @Test
    void consolidaSaldoNegativoTotaisEExtrato() {
        UUID empresa = UUID.randomUUID();
        TransactionEvent entrada = lancamento(empresa, 1, "ENTRADA", "100.00", DIA);
        consolidar.executar(entrada);
        consolidar.executar(lancamento(empresa, 2, "SAIDA", "130.00", DIA));

        assertThat(saldos(empresa)).singleElement().satisfies(d -> {
            assertThat(decimal(d, "saldoAbertura")).isEqualByComparingTo("0");
            assertThat(decimal(d, "totalEntradas")).isEqualByComparingTo("100.00");
            assertThat(decimal(d, "totalSaidas")).isEqualByComparingTo("130.00");
            assertThat(decimal(d, "saldoFechamento")).isEqualByComparingTo("-30.00");
        });
        assertThat(extrato(entrada.lancamentoId())).containsEntry("retroativo", true)
                .containsEntry("dataLancamento", "2026-12-10").containsEntry("dataRegistro", "2026-12-15");
        assertThat(mongo.find(query(where("empresaId").is(empresa.toString())), Document.class, "totais_diarios"))
                .hasSize(2);
    }

    @ParameterizedTest
    @ValueSource(longs = {1, 2, 3, 4, 5})
    void qualquerOrdemComDuplicatasDaOMesmoResultado(long semente) {
        UUID empresa = UUID.randomUUID();
        List<TransactionEvent> eventos = eventos(empresa, 25, semente);
        List<TransactionEvent> entregas = new ArrayList<>(eventos);
        entregas.addAll(eventos.subList(0, 8));
        Collections.shuffle(entregas, new Random(semente));

        entregas.forEach(consolidar::executar);

        conferir(empresa, eventos);
    }

    @Test
    void eventosSimultaneosDaMesmaEmpresaNaoSePerdem() throws Exception {
        UUID empresa = UUID.randomUUID();
        List<TransactionEvent> eventos = eventos(empresa, 60, 42);
        List<TransactionEvent> entregas = new ArrayList<>(eventos);
        entregas.addAll(eventos.subList(0, 20));

        // Mesma concorrência do consumidor.
        try (ExecutorService threads = Executors.newFixedThreadPool(4)) {
            List<Future<?>> envios = new ArrayList<>();
            entregas.forEach(e -> envios.add(threads.submit(() -> consolidar.executar(e))));
            for (Future<?> envio : envios) {
                envio.get();
            }
        }

        conferir(empresa, eventos);
    }

    @Test
    void atualizadoAteEsperaALacunaSerPreenchida() {
        UUID empresa = UUID.randomUUID();
        Instant t = Instant.parse("2026-12-15T15:00:00Z");
        consolidar.executar(lancamento(empresa, 1, "ENTRADA", "1.00", DIA));
        heartbeat.executar(ConsolidationHeartbeat.de(empresa, 1, t, "Padaria São João"));
        consolidar.executar(lancamento(empresa, 3, "ENTRADA", "1.00", DIA));
        heartbeat.executar(ConsolidationHeartbeat.de(empresa, 3, t.plusSeconds(15), null));

        assertThat(controle(empresa).getDate("atualizadoAte")).isEqualTo(t);

        consolidar.executar(lancamento(empresa, 2, "ENTRADA", "1.00", DIA));

        assertThat(controle(empresa).getDate("atualizadoAte")).isEqualTo(t.plusSeconds(15));
        assertThat(controle(empresa)).containsEntry("fusoHorario", "America/Sao_Paulo")
                .as("o heartbeat sem nome não apaga o anterior").containsEntry("razaoSocial", "Padaria São João");
    }

    private static List<TransactionEvent> eventos(UUID empresa, int quantidade, long semente) {
        Random r = new Random(semente);
        List<TransactionEvent> eventos = new ArrayList<>();
        for (int i = 1; i <= quantidade; i++) {
            eventos.add(lancamento(empresa, i, r.nextBoolean() ? "ENTRADA" : "SAIDA",
                    BigDecimal.valueOf(1 + r.nextInt(100_000), 2).toPlainString(), DIA.plusDays(r.nextInt(6))));
        }
        return eventos;
    }

    /** Compara com um cálculo independente: soma acumulada por dia. */
    private void conferir(UUID empresa, List<TransactionEvent> eventos) {
        TreeMap<LocalDate, BigDecimal> porDia = new TreeMap<>();
        eventos.forEach(e -> porDia.merge(e.dataLancamento(),
                new BigDecimal("ENTRADA".equals(e.tipo()) ? e.valor() : "-" + e.valor()), BigDecimal::add));
        BigDecimal acumulado = BigDecimal.ZERO;
        List<Document> saldos = saldos(empresa);
        assertThat(saldos).hasSameSizeAs(porDia.keySet());
        for (Document d : saldos) {
            assertThat(decimal(d, "saldoAbertura")).isEqualByComparingTo(acumulado);
            acumulado = acumulado.add(porDia.get(LocalDate.parse(d.getString("dataReferencia"))));
            assertThat(decimal(d, "saldoFechamento")).isEqualByComparingTo(acumulado);
        }
        assertThat(saldos.stream().mapToLong(d -> d.getLong("quantidadeLancamentos")).sum())
                .isEqualTo(eventos.size());
        assertThat(controle(empresa)).containsEntry("sequenciaContigua", (long) eventos.size())
                .containsEntry("sequenciasAdiantadas", List.of());
    }
}
