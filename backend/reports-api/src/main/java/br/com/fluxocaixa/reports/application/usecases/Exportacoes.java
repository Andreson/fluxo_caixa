package br.com.fluxocaixa.reports.application.usecases;

import br.com.fluxocaixa.reports.application.dto.JobExportacao;
import br.com.fluxocaixa.reports.application.dto.JobExportacao.Status;
import br.com.fluxocaixa.reports.application.dto.LinkTemporario;
import br.com.fluxocaixa.reports.application.dto.UsuarioAutenticado;
import br.com.fluxocaixa.reports.application.exceptions.ExportacaoIndisponivelException;
import br.com.fluxocaixa.reports.application.exceptions.NaoEncontradoException;
import br.com.fluxocaixa.reports.domain.model.Filtro;
import br.com.fluxocaixa.reports.domain.model.FormatoExportacao;
import br.com.fluxocaixa.reports.domain.model.Periodo;
import br.com.fluxocaixa.reports.infrastructure.audit.AuditoriaLeituraWriter;
import br.com.fluxocaixa.reports.infrastructure.mongo.repositories.JobExportacaoRepository;
import br.com.fluxocaixa.reports.infrastructure.storage.ArquivoStorage;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import java.io.InputStream;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;
import org.springframework.stereotype.Service;

/** Solicitação, situação e download. O processamento fica em {@link ProcessarExportacoes}. */
@Service
public class Exportacoes {

    private final JobExportacaoRepository jobs;
    private final ArquivoStorage arquivos;
    private final AuditoriaLeituraWriter auditoria;
    private final Clock relogio;
    private final Counter solicitadas;

    public Exportacoes(
            JobExportacaoRepository jobs, ArquivoStorage arquivos, AuditoriaLeituraWriter auditoria, Clock relogio,
            MeterRegistry metricas) {
        this.jobs = jobs;
        this.arquivos = arquivos;
        this.auditoria = auditoria;
        this.relogio = relogio;
        this.solicitadas = Counter.builder("exportacoes.solicitadas")
                .description("Exportações solicitadas")
                .register(metricas);
    }

    public JobExportacao solicitar(
            UsuarioAutenticado usuario, Periodo periodo, Filtro filtro, FormatoExportacao formato) {
        JobExportacao job = new JobExportacao(UUID.randomUUID(), usuario.empresaId(), usuario.nome(),
                Status.PENDENTE, periodo, filtro, formato, null, 0, null);
        // Auditoria antes do job: nenhuma exportação existe sem registro.
        auditoria.registrar(usuario.empresaId(), usuario.nome(), "EXPORTACAO_SOLICITADA");
        jobs.criar(job, relogio.instant());
        solicitadas.increment();
        return job;
    }

    public JobExportacao consultar(UUID empresaId, UUID id) {
        return jobs.buscar(empresaId, id)
                .orElseThrow(() -> new NaoEncontradoException("Exportação não encontrada."));
    }

    public InputStream baixar(UsuarioAutenticado usuario, UUID id) {
        JobExportacao job = concluida(usuario, id, FormatoExportacao.CSV, relogio.instant());
        auditoria.registrar(usuario.empresaId(), usuario.nome(), "EXPORTACAO_BAIXADA");
        return arquivos.abrir(job.chaveArquivo());
    }

    /** Pedir de novo gera outro endereço com o mesmo vencimento. */
    public LinkTemporario obterLink(UsuarioAutenticado usuario, UUID id) {
        Instant agora = relogio.instant();
        JobExportacao job = concluida(usuario, id, FormatoExportacao.PDF, agora);
        // A assinatura conta em segundos inteiros; arredondar para baixo nunca passa do prazo.
        Duration restante = Duration.ofSeconds(Duration.between(agora, job.expiraEm()).toSeconds());
        if (restante.isZero()) {
            throw new ExportacaoIndisponivelException(true);
        }
        auditoria.registrar(usuario.empresaId(), usuario.nome(), "EXPORTACAO_LINK_OBTIDO");
        String nome = "extrato-%s-a-%s.pdf".formatted(job.periodo().inicio(), job.periodo().fim());
        return new LinkTemporario(arquivos.assinarLeitura(job.chaveArquivo(), nome, restante), job.expiraEm());
    }

    /** Cada formato tem uma só forma de sair: o CSV com login e o PDF por link. */
    private JobExportacao concluida(UsuarioAutenticado usuario, UUID id, FormatoExportacao formato, Instant agora) {
        JobExportacao job = consultar(usuario.empresaId(), id);
        if (job.formato() != formato) {
            throw new NaoEncontradoException("Exportação em " + formato + " não encontrada.");
        }
        Status situacao = job.situacao(agora);
        if (situacao != Status.CONCLUIDA) {
            throw new ExportacaoIndisponivelException(situacao == Status.EXPIRADA);
        }
        return job;
    }
}
