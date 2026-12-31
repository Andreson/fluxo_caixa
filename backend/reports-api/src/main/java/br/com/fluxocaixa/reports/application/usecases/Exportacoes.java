package br.com.fluxocaixa.reports.application.usecases;

import br.com.fluxocaixa.reports.application.dto.JobExportacao;
import br.com.fluxocaixa.reports.application.dto.JobExportacao.Status;
import br.com.fluxocaixa.reports.application.dto.UsuarioAutenticado;
import br.com.fluxocaixa.reports.application.exceptions.ExportacaoIndisponivelException;
import br.com.fluxocaixa.reports.application.exceptions.NaoEncontradoException;
import br.com.fluxocaixa.reports.domain.model.Filtro;
import br.com.fluxocaixa.reports.domain.model.Periodo;
import br.com.fluxocaixa.reports.infrastructure.audit.AuditoriaLeituraWriter;
import br.com.fluxocaixa.reports.infrastructure.mongo.repositories.JobExportacaoRepository;
import br.com.fluxocaixa.reports.infrastructure.storage.ArquivoStorage;
import java.io.InputStream;
import java.time.Clock;
import java.util.UUID;
import org.springframework.stereotype.Service;

/** Solicitação, situação e download. O processamento fica em {@link ProcessarExportacoes}. */
@Service
public class Exportacoes {

    private final JobExportacaoRepository jobs;
    private final ArquivoStorage arquivos;
    private final AuditoriaLeituraWriter auditoria;
    private final Clock relogio;

    public Exportacoes(
            JobExportacaoRepository jobs, ArquivoStorage arquivos, AuditoriaLeituraWriter auditoria, Clock relogio) {
        this.jobs = jobs;
        this.arquivos = arquivos;
        this.auditoria = auditoria;
        this.relogio = relogio;
    }

    public JobExportacao solicitar(UsuarioAutenticado usuario, Periodo periodo, Filtro filtro) {
        JobExportacao job = new JobExportacao(UUID.randomUUID(), usuario.empresaId(), usuario.nome(),
                Status.PENDENTE, periodo, filtro, null, 0, null);
        // Auditoria antes do job: nenhuma exportação existe sem registro.
        auditoria.registrar(usuario.empresaId(), usuario.nome(), "EXPORTACAO_SOLICITADA");
        jobs.criar(job, relogio.instant());
        return job;
    }

    public JobExportacao consultar(UUID empresaId, UUID id) {
        return jobs.buscar(empresaId, id)
                .orElseThrow(() -> new NaoEncontradoException("Exportação não encontrada."));
    }

    public InputStream baixar(UsuarioAutenticado usuario, UUID id) {
        JobExportacao job = consultar(usuario.empresaId(), id);
        Status situacao = job.situacao(relogio.instant());
        if (situacao != Status.CONCLUIDA) {
            throw new ExportacaoIndisponivelException(situacao == Status.EXPIRADA);
        }
        auditoria.registrar(usuario.empresaId(), usuario.nome(), "EXPORTACAO_BAIXADA");
        return arquivos.abrir(job.chaveArquivo());
    }
}
