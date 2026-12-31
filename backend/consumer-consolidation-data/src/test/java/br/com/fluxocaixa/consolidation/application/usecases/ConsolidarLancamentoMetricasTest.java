package br.com.fluxocaixa.consolidation.application.usecases;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import br.com.fluxocaixa.consolidation.domain.model.ControleConsolidacao;
import br.com.fluxocaixa.consolidation.domain.model.SaldoDiario;
import br.com.fluxocaixa.consolidation.infrastructure.mongo.config.TransacaoMongo;
import br.com.fluxocaixa.consolidation.infrastructure.mongo.repositories.ProjecoesRepository;
import br.com.fluxocaixa.events.TransactionEvent;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class ConsolidarLancamentoMetricasTest {

    private static final Instant AGORA = Instant.parse("2026-12-31T12:00:00Z");

    @Test
    void contabilizaEventoAplicadoEDuplicado() {
        TransacaoMongo transacao = mock();
        ProjecoesRepository projecoes = mock();
        SimpleMeterRegistry metricas = new SimpleMeterRegistry();

        doAnswer(inv -> {
            ((Runnable) inv.getArgument(0)).run();
            return null;
        }).when(transacao).executar(any());

        UUID empresaId = UUID.randomUUID();
        UUID eventId = UUID.randomUUID();
        TransactionEvent evento = new TransactionEvent(
                eventId, TransactionEvent.RECORDED, TransactionEvent.SCHEMA_VERSION, "corr-1", empresaId,
                "America/Sao_Paulo", 1L, UUID.randomUUID(), null,
                new TransactionEvent.Categoria(UUID.randomUUID(), "Vendas"),
                new TransactionEvent.MeioPagamento("PIX", "PIX"),
                "ENTRADA", "LIQUIDADO", "Venda", "100.00", LocalDate.of(2026, 12, 31), AGORA, "operador.a");

        when(projecoes.bloquearControle(empresaId)).thenReturn(ControleConsolidacao.inicial());
        when(projecoes.jaProcessado(eventId)).thenReturn(false, true);
        when(projecoes.saldoDoDia(empresaId, evento.dataLancamento())).thenReturn(SaldoDiario.abrir(BigDecimal.ZERO));

        ConsolidarLancamento caso = new ConsolidarLancamento(
                transacao, projecoes, Clock.fixed(AGORA, ZoneOffset.UTC), metricas);
        caso.executar(evento);
        caso.executar(evento);

        assertThat(metricas.get("consolidacao.processados").tag("resultado", "aplicado").counter().count())
                .isEqualTo(1);
        assertThat(metricas.get("consolidacao.processados").tag("resultado", "duplicado").counter().count())
                .isEqualTo(1);
    }
}
