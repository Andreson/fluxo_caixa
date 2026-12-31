package br.com.fluxocaixa.reports.application.usecases;

import br.com.fluxocaixa.reports.application.dto.JobExportacao;
import br.com.fluxocaixa.reports.domain.services.CsvWriter;
import br.com.fluxocaixa.reports.infrastructure.mongo.entities.Controle;
import br.com.fluxocaixa.reports.infrastructure.mongo.repositories.JobExportacaoRepository;
import br.com.fluxocaixa.reports.infrastructure.mongo.repositories.ProjecoesLeituraRepository;
import br.com.fluxocaixa.reports.infrastructure.storage.ArquivoStorage;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.io.Writer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/** Gera os arquivos e apaga os vencidos. Várias instâncias podem executar ao mesmo tempo (D8). */
@Service
public class ProcessarExportacoes {

    static final Duration POSSE = Duration.ofMinutes(5);
    static final Duration VALIDADE = Duration.ofMinutes(15);
    static final int TENTATIVAS = 3;
    private static final Logger LOG = LoggerFactory.getLogger(ProcessarExportacoes.class);

    private final JobExportacaoRepository jobs;
    private final ProjecoesLeituraRepository projecoes;
    private final ArquivoStorage arquivos;
    private final Clock relogio;

    public ProcessarExportacoes(
            JobExportacaoRepository jobs, ProjecoesLeituraRepository projecoes, ArquivoStorage arquivos,
            Clock relogio) {
        this.jobs = jobs;
        this.projecoes = projecoes;
        this.arquivos = arquivos;
        this.relogio = relogio;
    }

    /** @return verdadeiro se havia um job para processar */
    public boolean processarProximo() {
        Instant agora = agora();
        Optional<JobExportacao> reservado = jobs.reservar(agora, agora.plus(POSSE));
        reservado.ifPresent(this::processar);
        return reservado.isPresent();
    }

    public void apagarVencidas() {
        for (JobExportacao job : jobs.vencidas(agora())) {
            // Se a exclusão falhar, o job continua na lista e é tentado de novo.
            arquivos.apagar(job.chaveArquivo());
            jobs.expirar(job);
        }
    }

    private void processar(JobExportacao job) {
        if (job.tentativas() > TENTATIVAS) {
            LOG.error("Exportação {} abandonada após {} tentativas", job.id(), TENTATIVAS);
            jobs.falhar(job);
            return;
        }
        Path temporario = null;
        try {
            // O envio só começa com o arquivo completo: nunca há arquivo parcial.
            temporario = Files.createTempFile("exportacao-", ".csv");
            Controle controle = projecoes.controle(job.empresaId());
            escrever(job, controle.fuso(), temporario);
            arquivos.gravar(job.chaveArquivo(), temporario);
            Instant concluido = agora();
            if (jobs.concluir(job, controle.atualizadoAte(), concluido, concluido.plus(VALIDADE))) {
                LOG.info("Exportação concluída: {}", job.id());
            } else {
                LOG.warn("Exportação {} já foi assumida por outra instância", job.id());
            }
        } catch (IOException | RuntimeException e) {
            LOG.error("Exportação {} falhou: {}", job.id(), e.getClass().getName());
            jobs.falhar(job);
        } finally {
            apagarTemporario(temporario);
        }
    }

    private void escrever(JobExportacao job, String fuso, Path destino) throws IOException {
        try (Writer saida = Files.newBufferedWriter(destino)) {
            CsvWriter csv = new CsvWriter(saida);
            projecoes.percorrerExtrato(job.empresaId(), job.periodo(), job.filtro(), fuso, linha -> {
                try {
                    csv.escrever(linha);
                } catch (IOException e) {
                    throw new UncheckedIOException(e);
                }
            });
        }
    }

    private static void apagarTemporario(Path arquivo) {
        try {
            if (arquivo != null) {
                Files.deleteIfExists(arquivo);
            }
        } catch (IOException e) {
            LOG.warn("Arquivo temporário não foi apagado: {}", e.getClass().getSimpleName());
        }
    }

    /** O MongoDB guarda milissegundos; a posse é comparada por igualdade. */
    private Instant agora() {
        return relogio.instant().truncatedTo(ChronoUnit.MILLIS);
    }
}
