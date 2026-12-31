package br.com.fluxocaixa.reports.api.controllers;

import br.com.fluxocaixa.reports.api.dto.BalanceReportResponse;
import br.com.fluxocaixa.reports.api.dto.CategoryReportResponse;
import br.com.fluxocaixa.reports.api.dto.ExportRequest;
import br.com.fluxocaixa.reports.api.dto.ExportRequest.TransactionType;
import br.com.fluxocaixa.reports.api.dto.ProblemResponse;
import br.com.fluxocaixa.reports.application.dto.RelatorioSaldo;
import br.com.fluxocaixa.reports.application.usecases.ConsultarSaldoDiario;
import br.com.fluxocaixa.reports.application.usecases.ConsultarTotaisFiltrados;
import br.com.fluxocaixa.reports.domain.exceptions.ConsultaInvalidaException;
import br.com.fluxocaixa.reports.domain.model.AgrupadorPeriodo;
import br.com.fluxocaixa.reports.domain.model.Filtro;
import br.com.fluxocaixa.reports.domain.model.Periodo;
import br.com.fluxocaixa.reports.infrastructure.security.TokenClaims;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.constraints.Pattern;
import java.time.Clock;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.MediaType;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping(path = "/v1/reports", produces = MediaType.APPLICATION_JSON_VALUE)
@Tag(name = "Relatórios", description = "Saldo diário consolidado e totais")
class ReportController {

    private static final String PROBLEMA = MediaType.APPLICATION_PROBLEM_JSON_VALUE;
    private static final List<String> PARAMETROS_SALDO = List.of(
            "start_date", "end_date", "type", "category_id", "payment_method_code", "group_by");
    private static final List<String> PARAMETROS_CATEGORIA = List.of(
            "start_date", "end_date", "type", "payment_method_code");

    private final ConsultarSaldoDiario saldo;
    private final ConsultarTotaisFiltrados totais;
    private final Clock relogio;

    ReportController(ConsultarSaldoDiario saldo, ConsultarTotaisFiltrados totais, Clock relogio) {
        this.saldo = saldo;
        this.totais = totais;
        this.relogio = relogio;
    }

    @GetMapping("/daily-balance")
    @Operation(summary = "Saldo ou totais filtrados por período (GERENTE)", operationId = "getDailyBalance",
            description = "Dias sem movimento repetem o último fechamento. Com type, category_id ou "
                    + "payment_method_code, opening_balance e closing_balance vêm nulos. Período máximo de 90 dias.")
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
            @Parameter(description = "Somente entradas ou somente saídas")
            @RequestParam(required = false) TransactionType type,
            @RequestParam(name = "category_id", required = false) UUID categoryId,
            @Parameter(description = "Código, como PIX", example = "PIX")
            @RequestParam(name = "payment_method_code", required = false)
            @Pattern(regexp = ExportRequest.CODIGO, message = "tem formato inválido") String paymentMethodCode,
            @Parameter(description = "A semana começa na segunda-feira")
            @RequestParam(name = "group_by", defaultValue = "DAY") AgrupadorPeriodo groupBy,
            @Parameter(hidden = true) @RequestParam Map<String, String> todos,
            @Parameter(hidden = true) @AuthenticationPrincipal Jwt token) {
        recusarDesconhecidos(todos, PARAMETROS_SALDO);
        UUID empresa = TokenClaims.usuario(token).empresaId();
        Periodo periodo = new Periodo(startDate, endDate);
        Filtro filtro = ExportRequest.filtro(type, categoryId, paymentMethodCode);
        RelatorioSaldo relatorio = filtro.ativo()
                ? totais.porDia(empresa, periodo, filtro) : saldo.executar(empresa, periodo);
        return BalanceReportResponse.de(relatorio.agrupar(groupBy), relogio.instant());
    }

    @GetMapping("/by-category")
    @Operation(summary = "Totais por categoria (GERENTE)", operationId = "getTotalsByCategory",
            description = "Só traz categorias com lançamentos no período, inclusive as inativas.")
    @ApiResponses({
        @ApiResponse(responseCode = "200", description = "Totais por categoria",
                content = @Content(schema = @Schema(implementation = CategoryReportResponse.class))),
        @ApiResponse(responseCode = "400", description = "Período ou parâmetro inválido",
                content = @Content(mediaType = PROBLEMA, schema = @Schema(implementation = ProblemResponse.class))),
        @ApiResponse(responseCode = "401", description = "Token ausente ou inválido",
                content = @Content(mediaType = PROBLEMA, schema = @Schema(implementation = ProblemResponse.class))),
        @ApiResponse(responseCode = "403", description = "Somente o GERENTE acessa relatórios",
                content = @Content(mediaType = PROBLEMA, schema = @Schema(implementation = ProblemResponse.class))),
        @ApiResponse(responseCode = "503", description = "Relatório indisponível",
                content = @Content(mediaType = PROBLEMA, schema = @Schema(implementation = ProblemResponse.class)))
    })
    CategoryReportResponse porCategoria(
            @Parameter(example = "2026-12-01") @RequestParam("start_date") LocalDate startDate,
            @Parameter(example = "2026-12-30") @RequestParam("end_date") LocalDate endDate,
            @Parameter(description = "Somente entradas ou somente saídas")
            @RequestParam(required = false) TransactionType type,
            @Parameter(description = "Código, como PIX", example = "PIX")
            @RequestParam(name = "payment_method_code", required = false)
            @Pattern(regexp = ExportRequest.CODIGO, message = "tem formato inválido") String paymentMethodCode,
            @Parameter(hidden = true) @RequestParam Map<String, String> todos,
            @Parameter(hidden = true) @AuthenticationPrincipal Jwt token) {
        recusarDesconhecidos(todos, PARAMETROS_CATEGORIA);
        return CategoryReportResponse.de(totais.porCategoria(TokenClaims.usuario(token).empresaId(),
                new Periodo(startDate, endDate), ExportRequest.filtro(type, null, paymentMethodCode)),
                relogio.instant());
    }

    /** Ignorar um filtro com nome errado devolveria números errados sem aviso. */
    private static void recusarDesconhecidos(Map<String, String> todos, List<String> aceitos) {
        if (!aceitos.containsAll(todos.keySet())) {
            throw new ConsultaInvalidaException("Parâmetro desconhecido. Use: " + String.join(", ", aceitos) + ".");
        }
    }
}
