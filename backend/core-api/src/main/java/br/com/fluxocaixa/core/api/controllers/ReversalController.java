package br.com.fluxocaixa.core.api.controllers;

import br.com.fluxocaixa.core.api.dto.ProblemResponse;
import br.com.fluxocaixa.core.api.dto.ReversalRequest;
import br.com.fluxocaixa.core.api.dto.TransactionResponse;
import br.com.fluxocaixa.core.application.dto.ComandoEstorno;
import br.com.fluxocaixa.core.application.dto.ResultadoRegistro;
import br.com.fluxocaixa.core.application.usecases.EstornarLancamento;
import br.com.fluxocaixa.core.infrastructure.security.TokenClaims;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;

@RestController
@Tag(name = "Lançamentos", description = "Registro e consulta de créditos e débitos")
class ReversalController {

    private static final String PROBLEMA = MediaType.APPLICATION_PROBLEM_JSON_VALUE;

    private final EstornarLancamento estornar;

    ReversalController(EstornarLancamento estornar) {
        this.estornar = estornar;
    }

    @PostMapping(path = "/v1/transactions/{id}/reverse",
            consumes = MediaType.APPLICATION_JSON_VALUE, produces = MediaType.APPLICATION_JSON_VALUE)
    @Operation(summary = "Estorna um lançamento pelo valor total (GERENTE)", operationId = "reverseTransaction",
            description = "Cria um lançamento inverso na data de hoje; o original continua somando no próprio dia.")
    @ApiResponses({
        @ApiResponse(responseCode = "201", description = "Estorno registrado",
                content = @Content(schema = @Schema(implementation = TransactionResponse.class))),
        @ApiResponse(responseCode = "200", description = "Repetição da mesma solicitação; devolve o estorno original",
                content = @Content(schema = @Schema(implementation = TransactionResponse.class))),
        @ApiResponse(responseCode = "400", description = "Requisição malformada ou sem motivo",
                content = @Content(mediaType = PROBLEMA, schema = @Schema(implementation = ProblemResponse.class))),
        @ApiResponse(responseCode = "401", description = "Token ausente ou inválido",
                content = @Content(mediaType = PROBLEMA, schema = @Schema(implementation = ProblemResponse.class))),
        @ApiResponse(responseCode = "403", description = "Somente o GERENTE pode estornar",
                content = @Content(mediaType = PROBLEMA, schema = @Schema(implementation = ProblemResponse.class))),
        @ApiResponse(responseCode = "404", description = "Lançamento inexistente ou de outra empresa",
                content = @Content(mediaType = PROBLEMA, schema = @Schema(implementation = ProblemResponse.class))),
        @ApiResponse(responseCode = "409", description = "Já estornado, é um estorno ou chave usada com outros dados",
                content = @Content(mediaType = PROBLEMA, schema = @Schema(implementation = ProblemResponse.class)))
    })
    ResponseEntity<TransactionResponse> estornar(
            @PathVariable UUID id,
            @Parameter(description = "Única por empresa. Repetição igual devolve 200; com dados diferentes, 409.")
            @RequestHeader("Idempotency-Key") @NotBlank @Size(max = 100) String idempotencyKey,
            @Valid @RequestBody ReversalRequest corpo,
            @Parameter(hidden = true) @AuthenticationPrincipal Jwt token) {
        ResultadoRegistro resultado = estornar.executar(
                TokenClaims.usuario(token), new ComandoEstorno(idempotencyKey, id, corpo.reason()));
        return ResponseEntity.status(resultado.novo() ? HttpStatus.CREATED : HttpStatus.OK)
                .body(TransactionResponse.de(resultado.lancamento()));
    }
}
