package br.com.fluxocaixa.reports.application.usecases;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import br.com.fluxocaixa.reports.application.dto.JobExportacao;
import br.com.fluxocaixa.reports.application.dto.JobExportacao.Status;
import br.com.fluxocaixa.reports.application.dto.UsuarioAutenticado;
import br.com.fluxocaixa.reports.domain.model.Filtro;
import br.com.fluxocaixa.reports.domain.model.FormatoExportacao;
import br.com.fluxocaixa.reports.domain.model.Periodo;
import br.com.fluxocaixa.reports.infrastructure.audit.AuditoriaLeituraWriter;
import br.com.fluxocaixa.reports.infrastructure.mongo.entities.Controle;
import br.com.fluxocaixa.reports.infrastructure.mongo.repositories.JobExportacaoRepository;
import br.com.fluxocaixa.reports.infrastructure.mongo.repositories.ProjecoesLeituraRepository;
import br.com.fluxocaixa.reports.infrastructure.storage.ArquivoStorage;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class ExportacaoMetricasTest {

    private static final Instant AGORA = Instant.parse("2026-12-31T12:00:00Z");
    private static final Periodo PERIODO = new Periodo(LocalDate.of(2026, 12, 1), LocalDate.of(2026, 12, 31));

    @Test
    void contabilizaSolicitacoesDeExportacao() {
        JobExportacaoRepository jobs = mock();
        ArquivoStorage arquivos = mock();
        AuditoriaLeituraWriter auditoria = mock();
        SimpleMeterRegistry metricas = new SimpleMeterRegistry();

        Exportacoes caso = new Exportacoes(jobs, arquivos, auditoria, Clock.fixed(AGORA, ZoneOffset.UTC), metricas);
        caso.solicitar(new UsuarioAutenticado(UUID.randomUUID(), "gerente.a"), PERIODO, Filtro.NENHUM,
                FormatoExportacao.CSV);

        assertThat(metricas.get("exportacoes.solicitadas").counter().count()).isEqualTo(1);
    }

    @Test
    void contabilizaConcluidaFalhaAbandonadaEDuracao() {
        JobExportacaoRepository jobs = mock();
        ProjecoesLeituraRepository projecoes = mock();
        ArquivoStorage arquivos = mock();
        SimpleMeterRegistry metricas = new SimpleMeterRegistry();

        UUID empresaId = UUID.randomUUID();
        JobExportacao ok = job(empresaId, 1);
        JobExportacao falha = job(empresaId, 1);
        JobExportacao abandonada = job(empresaId, ProcessarExportacoes.TENTATIVAS + 1);

        when(jobs.reservar(any(), any()))
                .thenReturn(Optional.of(ok), Optional.of(falha), Optional.of(abandonada));
        when(projecoes.controle(empresaId))
                .thenReturn(new Controle(AGORA, "America/Sao_Paulo", null))
                .thenThrow(new IllegalStateException("erro"));
        when(jobs.concluir(any(), any(), any(), any())).thenReturn(true);

        ProcessarExportacoes caso = new ProcessarExportacoes(
                jobs, projecoes, arquivos, Clock.fixed(AGORA, ZoneOffset.UTC), metricas);
        assertThat(caso.processarProximo()).isTrue();
        assertThat(caso.processarProximo()).isTrue();
        assertThat(caso.processarProximo()).isTrue();

        assertThat(metricas.get("exportacoes.processadas").tag("resultado", "concluida").counter().count())
                .isEqualTo(1);
        assertThat(metricas.get("exportacoes.processadas").tag("resultado", "falha").counter().count())
                .isEqualTo(1);
        assertThat(metricas.get("exportacoes.processadas").tag("resultado", "abandonada").counter().count())
                .isEqualTo(1);
        assertThat(metricas.get("exportacoes.duracao").timer().count()).isEqualTo(2);
    }

    private static JobExportacao job(UUID empresaId, int tentativas) {
        return new JobExportacao(UUID.randomUUID(), empresaId, "gerente.a", Status.PROCESSANDO,
                PERIODO, Filtro.NENHUM, FormatoExportacao.CSV, AGORA.plusSeconds(300), tentativas, null);
    }
}
