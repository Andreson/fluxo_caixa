package br.com.fluxocaixa.reports.api;

import br.com.fluxocaixa.reports.application.ConsultaInvalidaException;
import br.com.fluxocaixa.reports.application.ConsultarSaldoDiario;
import br.com.fluxocaixa.reports.infrastructure.security.TokenClaims;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.time.Clock;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import org.springframework.http.MediaType;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping(path = "/v1/reports", produces = MediaType.APPLICATION_JSON_VALUE)
@Tag(name = "Relatórios", description = "Saldo diário consolidado")
class ReportController {

    private static final String PROBLEMA = MediaType.APPLICATION_PROBLEM_JSON_VALUE;
    private static final List<String> PARAMETROS = List.of("start_date", "end_date");

    private final ConsultarSaldoDiario consultar;
    private final Clock relogio;

    ReportController(ConsultarSaldoDiario consultar, Clock relogio) {
        this.consultar = consultar;
        this.relogio = relogio;
    }

    @GetMapping("/daily-balance")
    @Operation(summary = "Saldo por dia (GERENTE)", operationId = "getDailyBalance",
            description = "Dias sem movimento repetem o último fechamento. Período máximo de 90 dias.")
    @ApiResponses({
        @ApiResponse(responseCode = "200", description = "Relatório",
                content = @Content(schema = @Schema(implementation = BalanceReportResponse.class))),
        @ApiResponse(responseCode = "400", description = "Período ou parâmetro inválido",
                content = @Content(mediaType = PROBLEMA, schema = @Schema(implementation = ProblemResponse.class))),
        @ApiResponse(responseCode = "401", description = "Token ausente ou inválido",
                content = @Content(mediaType = PROBLEMA, schema = @Schema(implementation = ProblemResponse.class))),
        @ApiResponse(responseCode = "403", description = "Somente o GERENTE acessa relatórios",
                content = @Content(mediaType = PROBLEMA, schema = @Schema(implementation = ProblemResponse.class))),
        @ApiResponse(responseCode = "503", description = "Relatório indisponível",
                content = @Content(mediaType = PROBLEMA, schema = @Schema(implementation = ProblemResponse.class)))
    })
    BalanceReportResponse saldoDiario(
            @Parameter(example = "2026-12-01") @RequestParam("start_date") LocalDate startDate,
            @Parameter(example = "2026-12-30") @RequestParam("end_date") LocalDate endDate,
            @Parameter(hidden = true) @RequestParam Map<String, String> todos,
            @Parameter(hidden = true) @AuthenticationPrincipal Jwt token) {
        // Ignorar um filtro ainda não suportado (US5) devolveria números errados sem aviso.
        if (!PARAMETROS.containsAll(todos.keySet())) {
            throw new ConsultaInvalidaException("Parâmetro não suportado. Use somente start_date e end_date.");
        }
        return BalanceReportResponse.de(
                consultar.executar(TokenClaims.usuario(token).empresaId(), startDate, endDate), relogio.instant());
    }
}
