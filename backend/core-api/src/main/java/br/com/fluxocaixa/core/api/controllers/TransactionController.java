package br.com.fluxocaixa.core.api.controllers;

import br.com.fluxocaixa.core.api.dto.ProblemResponse;
import br.com.fluxocaixa.core.api.dto.TransactionPageResponse;
import br.com.fluxocaixa.core.api.dto.TransactionRequest;
import br.com.fluxocaixa.core.api.dto.TransactionResponse;
import br.com.fluxocaixa.core.application.dto.ComandoRegistro;
import br.com.fluxocaixa.core.application.dto.ResultadoRegistro;
import br.com.fluxocaixa.core.application.usecases.ListarLancamentosRecentes;
import br.com.fluxocaixa.core.application.usecases.RegistrarLancamento;
import br.com.fluxocaixa.core.infrastructure.persistence.entities.LancamentoEntity;
import br.com.fluxocaixa.core.infrastructure.security.TokenClaims;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import org.springframework.data.domain.Slice;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/v1/transactions")
@Tag(name = "Lançamentos", description = "Registro e consulta de créditos e débitos")
class TransactionController {

    private static final String PROBLEMA = MediaType.APPLICATION_PROBLEM_JSON_VALUE;

    private final RegistrarLancamento registrar;
    private final ListarLancamentosRecentes listar;

    TransactionController(RegistrarLancamento registrar, ListarLancamentosRecentes listar) {
        this.registrar = registrar;
        this.listar = listar;
    }

    @PostMapping(consumes = MediaType.APPLICATION_JSON_VALUE, produces = MediaType.APPLICATION_JSON_VALUE)
    @Operation(summary = "Registra um lançamento (OPERADOR, GERENTE)", operationId = "createTransaction")
    @ApiResponses({
        @ApiResponse(responseCode = "201", description = "Lançamento registrado",
                content = @Content(schema = @Schema(implementation = TransactionResponse.class))),
        @ApiResponse(responseCode = "200", description = "Repetição da mesma solicitação; devolve o original",
                content = @Content(schema = @Schema(implementation = TransactionResponse.class))),
        @ApiResponse(responseCode = "400", description = "Requisição malformada",
                content = @Content(mediaType = PROBLEMA, schema = @Schema(implementation = ProblemResponse.class))),
        @ApiResponse(responseCode = "401", description = "Token ausente ou inválido",
                content = @Content(mediaType = PROBLEMA, schema = @Schema(implementation = ProblemResponse.class))),
        @ApiResponse(responseCode = "403", description = "Perfil sem permissão ou empresa inativa",
                content = @Content(mediaType = PROBLEMA, schema = @Schema(implementation = ProblemResponse.class))),
        @ApiResponse(responseCode = "409", description = "Chave já usada com dados diferentes",
                content = @Content(mediaType = PROBLEMA, schema = @Schema(implementation = ProblemResponse.class))),
        @ApiResponse(responseCode = "415", description = "Tipo de conteúdo não aceito",
                content = @Content(mediaType = PROBLEMA, schema = @Schema(implementation = ProblemResponse.class))),
        @ApiResponse(responseCode = "422", description = "Regra de negócio violada",
                content = @Content(mediaType = PROBLEMA, schema = @Schema(implementation = ProblemResponse.class)))
    })
    ResponseEntity<TransactionResponse> registrar(
            @Parameter(description = "Única por empresa. Repetição igual devolve 200; com dados diferentes, 409.")
            @RequestHeader("Idempotency-Key") @NotBlank @Size(max = 100) String idempotencyKey,
            @Valid @RequestBody TransactionRequest corpo,
            @Parameter(hidden = true) @AuthenticationPrincipal Jwt token) {
        ResultadoRegistro resultado = registrar.executar(
                TokenClaims.usuario(token),
                new ComandoRegistro(
                        idempotencyKey, corpo.type(), new BigDecimal(corpo.amount()), corpo.transactionDate(),
                        corpo.categoryId(), corpo.paymentMethodId(), corpo.description()));
        return ResponseEntity.status(resultado.novo() ? HttpStatus.CREATED : HttpStatus.OK)
                .body(TransactionResponse.de(resultado.lancamento()));
    }

    @GetMapping(produces = MediaType.APPLICATION_JSON_VALUE)
    @Operation(summary = "Lançamentos registrados nos últimos 7 dias, sem saldo nem totais",
            operationId = "listRecentTransactions",
            description = "OPERADOR recebe só os próprios; GERENTE recebe os de toda a empresa.")
    @ApiResponses({
        @ApiResponse(responseCode = "200", description = "Página de lançamentos, do mais recente ao mais antigo",
                content = @Content(schema = @Schema(implementation = TransactionPageResponse.class))),
        @ApiResponse(responseCode = "400", description = "Paginação inválida",
                content = @Content(mediaType = PROBLEMA, schema = @Schema(implementation = ProblemResponse.class))),
        @ApiResponse(responseCode = "401", description = "Token ausente ou inválido",
                content = @Content(mediaType = PROBLEMA, schema = @Schema(implementation = ProblemResponse.class))),
        @ApiResponse(responseCode = "403", description = "Perfil sem permissão",
                content = @Content(mediaType = PROBLEMA, schema = @Schema(implementation = ProblemResponse.class)))
    })
    TransactionPageResponse listar(
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size,
            @Parameter(hidden = true) @AuthenticationPrincipal Jwt token) {
        Slice<LancamentoEntity> pagina = listar.executar(TokenClaims.usuario(token), page, size);
        return new TransactionPageResponse(
                pagina.getContent().stream().map(TransactionResponse::de).toList(), pagina.hasNext());
    }
}
