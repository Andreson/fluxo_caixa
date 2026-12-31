package br.com.fluxocaixa.reports.api.controllers;

import br.com.fluxocaixa.reports.api.dto.ExportJobResponse;
import br.com.fluxocaixa.reports.api.dto.ExportLinkResponse;
import br.com.fluxocaixa.reports.api.dto.ExportRequest;
import br.com.fluxocaixa.reports.api.dto.ProblemResponse;
import br.com.fluxocaixa.reports.application.dto.JobExportacao;
import br.com.fluxocaixa.reports.application.usecases.Exportacoes;
import br.com.fluxocaixa.reports.domain.model.Periodo;
import br.com.fluxocaixa.reports.infrastructure.security.TokenClaims;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.headers.Header;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.util.UUID;
import org.springframework.core.io.InputStreamResource;
import org.springframework.core.io.Resource;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;

@RestController
@RequestMapping("/v1/reports/export")
@Tag(name = "Exportação", description = "Extrato detalhado em CSV ou PDF")
class ExportController {

    private static final String JSON = MediaType.APPLICATION_JSON_VALUE;
    private static final String PROBLEMA = MediaType.APPLICATION_PROBLEM_JSON_VALUE;

    private final Exportacoes exportacoes;
    private final Clock relogio;

    ExportController(Exportacoes exportacoes, Clock relogio) {
        this.exportacoes = exportacoes;
        this.relogio = relogio;
    }

    @PostMapping(consumes = JSON, produces = JSON)
    @Operation(summary = "Solicita o extrato em CSV ou PDF (GERENTE)", operationId = "requestExport",
            description = "Responde na hora. Consulte a situação no endereço do header Location.")
    @ApiResponses({
        @ApiResponse(responseCode = "202", description = "Aceita",
                headers = @Header(name = "Location", schema = @Schema(type = "string")),
                content = @Content(mediaType = JSON, schema = @Schema(implementation = ExportJobResponse.class))),
        @ApiResponse(responseCode = "400", description = "Período, filtro ou identificador inválido",
                content = @Content(mediaType = PROBLEMA, schema = @Schema(implementation = ProblemResponse.class))),
        @ApiResponse(responseCode = "401", description = "Token ausente ou inválido",
                content = @Content(mediaType = PROBLEMA, schema = @Schema(implementation = ProblemResponse.class))),
        @ApiResponse(responseCode = "403", description = "Somente o GERENTE exporta",
                content = @Content(mediaType = PROBLEMA, schema = @Schema(implementation = ProblemResponse.class))),
        @ApiResponse(responseCode = "503", description = "Serviço indisponível",
                content = @Content(mediaType = PROBLEMA, schema = @Schema(implementation = ProblemResponse.class)))
    })
    ResponseEntity<ExportJobResponse> solicitar(
            @Valid @RequestBody ExportRequest pedido,
            @Parameter(hidden = true) @AuthenticationPrincipal Jwt token) {
        JobExportacao job = exportacoes.solicitar(TokenClaims.usuario(token),
                new Periodo(pedido.startDate(), pedido.endDate()), pedido.filtro(), pedido.formato());
        return ResponseEntity.accepted()
                .location(ServletUriComponentsBuilder.fromCurrentRequestUri().pathSegment(job.id().toString())
                        .build().toUri())
                .body(ExportJobResponse.de(job, relogio.instant()));
    }

    @GetMapping(path = "/{jobId}", produces = JSON)
    @Operation(summary = "Situação da exportação (GERENTE)", operationId = "getExport")
    @ApiResponses({
        @ApiResponse(responseCode = "200", description = "Situação atual",
                content = @Content(mediaType = JSON, schema = @Schema(implementation = ExportJobResponse.class))),
        @ApiResponse(responseCode = "400", description = "Período, filtro ou identificador inválido",
                content = @Content(mediaType = PROBLEMA, schema = @Schema(implementation = ProblemResponse.class))),
        @ApiResponse(responseCode = "401", description = "Token ausente ou inválido",
                content = @Content(mediaType = PROBLEMA, schema = @Schema(implementation = ProblemResponse.class))),
        @ApiResponse(responseCode = "403", description = "Somente o GERENTE exporta",
                content = @Content(mediaType = PROBLEMA, schema = @Schema(implementation = ProblemResponse.class))),
        @ApiResponse(responseCode = "404", description = "Inexistente ou de outra empresa",
                content = @Content(mediaType = PROBLEMA, schema = @Schema(implementation = ProblemResponse.class))),
        @ApiResponse(responseCode = "503", description = "Serviço indisponível",
                content = @Content(mediaType = PROBLEMA, schema = @Schema(implementation = ProblemResponse.class)))
    })
    ExportJobResponse situacao(
            @PathVariable UUID jobId, @Parameter(hidden = true) @AuthenticationPrincipal Jwt token) {
        return ExportJobResponse.de(
                exportacoes.consultar(TokenClaims.usuario(token).empresaId(), jobId), relogio.instant());
    }

    @PostMapping(path = "/{jobId}/download-link", produces = JSON)
    @Operation(summary = "Obtém o link temporário do PDF (GERENTE)", operationId = "createExportLink",
            description = "O endereço dispensa login e vence 15 minutos após a conclusão do arquivo. Cada pedido "
                    + "fica registrado e não prorroga o prazo.")
    @ApiResponses({
        @ApiResponse(responseCode = "200", description = "Link temporário",
                content = @Content(mediaType = JSON, schema = @Schema(implementation = ExportLinkResponse.class))),
        @ApiResponse(responseCode = "400", description = "Identificador malformado",
                content = @Content(mediaType = PROBLEMA, schema = @Schema(implementation = ProblemResponse.class))),
        @ApiResponse(responseCode = "401", description = "Token ausente ou inválido",
                content = @Content(mediaType = PROBLEMA, schema = @Schema(implementation = ProblemResponse.class))),
        @ApiResponse(responseCode = "403", description = "Somente o GERENTE exporta",
                content = @Content(mediaType = PROBLEMA, schema = @Schema(implementation = ProblemResponse.class))),
        @ApiResponse(responseCode = "404", description = "Inexistente, de outra empresa ou em CSV",
                content = @Content(mediaType = PROBLEMA, schema = @Schema(implementation = ProblemResponse.class))),
        @ApiResponse(responseCode = "409", description = "Ainda não concluída, ou falhou",
                content = @Content(mediaType = PROBLEMA, schema = @Schema(implementation = ProblemResponse.class))),
        @ApiResponse(responseCode = "410", description = "Prazo de 15 minutos vencido",
                content = @Content(mediaType = PROBLEMA, schema = @Schema(implementation = ProblemResponse.class))),
        @ApiResponse(responseCode = "503", description = "Serviço indisponível",
                content = @Content(mediaType = PROBLEMA, schema = @Schema(implementation = ProblemResponse.class)))
    })
    ExportLinkResponse obterLink(
            @PathVariable UUID jobId, @Parameter(hidden = true) @AuthenticationPrincipal Jwt token) {
        return ExportLinkResponse.de(exportacoes.obterLink(TokenClaims.usuario(token), jobId));
    }

    @GetMapping(path = "/{jobId}/download", produces = "text/csv")
    @Operation(summary = "Baixa o CSV (GERENTE)", operationId = "downloadExport",
            description = "UTF-8, separador ponto e vírgula e vírgula decimal. Saídas têm valor negativo. "
                    + "Textos que a planilha leria como fórmula recebem um apóstrofo inicial.")
    @ApiResponses({
        @ApiResponse(responseCode = "200", description = "Arquivo",
                content = @Content(mediaType = "text/csv", schema = @Schema(type = "string", format = "binary"))),
        @ApiResponse(responseCode = "400", description = "Período, filtro ou identificador inválido",
                content = @Content(mediaType = PROBLEMA, schema = @Schema(implementation = ProblemResponse.class))),
        @ApiResponse(responseCode = "401", description = "Token ausente ou inválido",
                content = @Content(mediaType = PROBLEMA, schema = @Schema(implementation = ProblemResponse.class))),
        @ApiResponse(responseCode = "403", description = "Somente o GERENTE exporta",
                content = @Content(mediaType = PROBLEMA, schema = @Schema(implementation = ProblemResponse.class))),
        @ApiResponse(responseCode = "404", description = "Inexistente, de outra empresa ou em PDF",
                content = @Content(mediaType = PROBLEMA, schema = @Schema(implementation = ProblemResponse.class))),
        @ApiResponse(responseCode = "409", description = "Ainda não concluída, ou falhou",
                content = @Content(mediaType = PROBLEMA, schema = @Schema(implementation = ProblemResponse.class))),
        @ApiResponse(responseCode = "410", description = "Prazo de 15 minutos vencido",
                content = @Content(mediaType = PROBLEMA, schema = @Schema(implementation = ProblemResponse.class))),
        @ApiResponse(responseCode = "503", description = "Serviço indisponível",
                content = @Content(mediaType = PROBLEMA, schema = @Schema(implementation = ProblemResponse.class)))
    })
    ResponseEntity<Resource> baixar(
            @PathVariable UUID jobId, @Parameter(hidden = true) @AuthenticationPrincipal Jwt token) {
        Resource arquivo = new InputStreamResource(exportacoes.baixar(TokenClaims.usuario(token), jobId));
        return ResponseEntity.ok()
                .contentType(new MediaType("text", "csv", StandardCharsets.UTF_8))
                .header(HttpHeaders.CONTENT_DISPOSITION,
                        ContentDisposition.attachment().filename("extrato-" + jobId + ".csv").build().toString())
                .body(arquivo);
    }
}
