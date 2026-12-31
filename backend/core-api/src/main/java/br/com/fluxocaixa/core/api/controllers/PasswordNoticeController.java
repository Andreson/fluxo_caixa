package br.com.fluxocaixa.core.api.controllers;

import br.com.fluxocaixa.core.api.dto.PasswordNoticeResponse;
import br.com.fluxocaixa.core.api.dto.ProblemResponse;
import br.com.fluxocaixa.core.application.usecases.AvisoDeSenha;
import br.com.fluxocaixa.core.infrastructure.security.TokenClaims;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping(path = "/v1/me/password-notice", produces = MediaType.APPLICATION_JSON_VALUE)
@Tag(name = "Usuários", description = "Gestão dos usuários da empresa, só para o Gerente")
class PasswordNoticeController {

    private static final String PROBLEMA = MediaType.APPLICATION_PROBLEM_JSON_VALUE;

    private final AvisoDeSenha aviso;

    PasswordNoticeController(AvisoDeSenha aviso) {
        this.aviso = aviso;
    }

    @GetMapping
    @Operation(summary = "Aviso de senha redefinida (OPERADOR, GERENTE)", operationId = "getPasswordNotice")
    @ApiResponses({
        @ApiResponse(responseCode = "200", description = "Há uma redefinição não confirmada"),
        @ApiResponse(responseCode = "204", description = "Nada a avisar", content = @Content),
        @ApiResponse(responseCode = "401", description = "Token ausente ou inválido",
                content = @Content(mediaType = PROBLEMA, schema = @Schema(implementation = ProblemResponse.class))),
        @ApiResponse(responseCode = "403", description = "Perfil sem permissão",
                content = @Content(mediaType = PROBLEMA, schema = @Schema(implementation = ProblemResponse.class)))
    })
    ResponseEntity<PasswordNoticeResponse> consultar(@Parameter(hidden = true) @AuthenticationPrincipal Jwt token) {
        return aviso.consultar(TokenClaims.usuario(token)).map(PasswordNoticeResponse::de)
                .map(ResponseEntity::ok).orElseGet(() -> ResponseEntity.noContent().build());
    }

    @DeleteMapping
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Operation(summary = "Confirma a leitura do aviso; repetir não tem efeito", operationId = "dismissPasswordNotice")
    @ApiResponses({
        @ApiResponse(responseCode = "204", description = "Confirmado"),
        @ApiResponse(responseCode = "401", description = "Token ausente ou inválido",
                content = @Content(mediaType = PROBLEMA, schema = @Schema(implementation = ProblemResponse.class))),
        @ApiResponse(responseCode = "403", description = "Perfil sem permissão",
                content = @Content(mediaType = PROBLEMA, schema = @Schema(implementation = ProblemResponse.class)))
    })
    void confirmar(@Parameter(hidden = true) @AuthenticationPrincipal Jwt token) {
        aviso.confirmar(TokenClaims.usuario(token));
    }
}
