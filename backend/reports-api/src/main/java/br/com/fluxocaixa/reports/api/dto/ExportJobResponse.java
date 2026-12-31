package br.com.fluxocaixa.reports.api.dto;

import static io.swagger.v3.oas.annotations.media.Schema.RequiredMode.REQUIRED;

import br.com.fluxocaixa.reports.application.dto.JobExportacao;
import br.com.fluxocaixa.reports.application.dto.JobExportacao.Status;
import br.com.fluxocaixa.reports.domain.model.FormatoExportacao;
import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;
import java.util.UUID;

@Schema(name = "ExportJob")
public record ExportJobResponse(
        @Schema(requiredMode = REQUIRED) @JsonProperty("job_id") UUID jobId,
        @Schema(requiredMode = REQUIRED) Status status,
        @Schema(requiredMode = REQUIRED) FormatoExportacao format,
        @Schema(nullable = true, description = "Presente só no CSV em CONCLUIDA; o PDF usa download-link") @JsonProperty("download_path")
        String downloadPath,
        @Schema(nullable = true, description = "15 minutos após a conclusão") @JsonProperty("expires_at")
        Instant expiresAt) {

    public static ExportJobResponse de(JobExportacao job, Instant agora) {
        Status situacao = job.situacao(agora);
        return new ExportJobResponse(job.id(), situacao, job.formato(),
                situacao == Status.CONCLUIDA && job.formato() == FormatoExportacao.CSV
                ? "/v1/reports/export/" + job.id() + "/download" : null, job.expiraEm());
    }
}
