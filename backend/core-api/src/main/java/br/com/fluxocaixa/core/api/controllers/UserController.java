package br.com.fluxocaixa.core.api.controllers;

import br.com.fluxocaixa.core.api.dto.ProblemResponse;
import br.com.fluxocaixa.core.api.dto.TemporaryPasswordResponse;
import br.com.fluxocaixa.core.api.dto.UserCreatedResponse;
import br.com.fluxocaixa.core.api.dto.UserPageResponse;
import br.com.fluxocaixa.core.api.dto.UserRequest;
import br.com.fluxocaixa.core.api.dto.UserResponse;
import br.com.fluxocaixa.core.application.dto.SenhaGerada;
import br.com.fluxocaixa.core.application.dto.Usuario;
import br.com.fluxocaixa.core.application.usecases.AlterarSituacaoUsuario;
import br.com.fluxocaixa.core.application.usecases.CadastrarUsuario;
import br.com.fluxocaixa.core.application.usecases.GerarSenhaProvisoria;
import br.com.fluxocaixa.core.application.usecases.ListarUsuarios;
import br.com.fluxocaixa.core.domain.model.SituacaoUsuario;
import br.com.fluxocaixa.core.infrastructure.security.TokenClaims;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.headers.Header;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import java.net.URI;
import java.util.UUID;
import org.springframework.data.domain.Slice;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping(path = "/v1/users", produces = MediaType.APPLICATION_JSON_VALUE)
@Tag(name = "Usuários", description = "Gestão dos usuários da empresa, só para o Gerente")
class UserController {

    private static final String PROBLEMA = MediaType.APPLICATION_PROBLEM_JSON_VALUE;

    private final ListarUsuarios listar;
    private final CadastrarUsuario cadastrar;
    private final AlterarSituacaoUsuario situacao;
    private final GerarSenhaProvisoria senha;

    UserController(
            ListarUsuarios listar, CadastrarUsuario cadastrar, AlterarSituacaoUsuario situacao,
            GerarSenhaProvisoria senha) {
        this.listar = listar;
        this.cadastrar = cadastrar;
        this.situacao = situacao;
        this.senha = senha;
    }

    @GetMapping
    @Operation(summary = "Lista os usuários da empresa (GERENTE)", operationId = "listUsers")
    @ApiResponses({
        @ApiResponse(responseCode = "200", description = "Até 20 usuários por página"),
        @ApiResponse(responseCode = "400", description = "Filtro ou página inválidos",
                content = @Content(mediaType = PROBLEMA, schema = @Schema(implementation = ProblemResponse.class))),
        @ApiResponse(responseCode = "401", description = "Token ausente ou inválido",
                content = @Content(mediaType = PROBLEMA, schema = @Schema(implementation = ProblemResponse.class))),
        @ApiResponse(responseCode = "403", description = "Só o Gerente ativo da empresa",
                content = @Content(mediaType = PROBLEMA, schema = @Schema(implementation = ProblemResponse.class))),
        @ApiResponse(responseCode = "503", description = "Gestão de usuários indisponível; o registro de lançamentos continua",
                content = @Content(mediaType = PROBLEMA, schema = @Schema(implementation = ProblemResponse.class)))
    })
    UserPageResponse listar(
            @Parameter(description = "Filtra por situação; sem ele, lista todos")
            @RequestParam(required = false) SituacaoUsuario status,
            @RequestParam(defaultValue = "0") @Min(0) @Max(10_000) int page,
            @Parameter(hidden = true) @AuthenticationPrincipal Jwt token) {
        Slice<Usuario> pagina = listar.executar(
                TokenClaims.usuario(token), status == null ? null : status == SituacaoUsuario.ATIVO, page);
        return new UserPageResponse(pagina.map(UserResponse::de).getContent(), pagina.hasNext());
    }

    @PostMapping(consumes = MediaType.APPLICATION_JSON_VALUE)
    @Operation(summary = "Cadastra um usuário na empresa do autor (GERENTE)", operationId = "createUser",
            description = "Só esta resposta traz a senha provisória. Se ela se perder, consulte a lista e gere outra.")
    @ApiResponses({
        @ApiResponse(responseCode = "201", description = "Usuário criado",
                headers = @Header(name = "Location", description = "Endereço do usuário",
                        schema = @Schema(type = "string"))),
        @ApiResponse(responseCode = "400", description = "Campo inválido ou desconhecido",
                content = @Content(mediaType = PROBLEMA, schema = @Schema(implementation = ProblemResponse.class))),
        @ApiResponse(responseCode = "401", description = "Token ausente ou inválido",
                content = @Content(mediaType = PROBLEMA, schema = @Schema(implementation = ProblemResponse.class))),
        @ApiResponse(responseCode = "403", description = "Só o Gerente ativo da empresa",
                content = @Content(mediaType = PROBLEMA, schema = @Schema(implementation = ProblemResponse.class))),
        @ApiResponse(responseCode = "409", description = "Nome de usuário ou e-mail já em uso; o campo vem em field",
                content = @Content(mediaType = PROBLEMA, schema = @Schema(implementation = ProblemResponse.class))),
        @ApiResponse(responseCode = "503", description = "Gestão de usuários indisponível; o registro de lançamentos continua",
                content = @Content(mediaType = PROBLEMA, schema = @Schema(implementation = ProblemResponse.class)))
    })
    ResponseEntity<UserCreatedResponse> criar(
            @Valid @RequestBody UserRequest corpo,
            @Parameter(hidden = true) @AuthenticationPrincipal Jwt token,
            @Parameter(hidden = true) HttpServletRequest requisicao) {
        SenhaGerada gerada = cadastrar.executar(TokenClaims.usuario(token), corpo.comando());
        return ResponseEntity.created(URI.create(requisicao.getContextPath() + "/v1/users/" + gerada.usuario().id()))
                .body(UserCreatedResponse.de(gerada));
    }

    @PostMapping("/{userId}/disable")
    @Operation(summary = "Desabilita e encerra as sessões (GERENTE)", operationId = "disableUser",
            description = "As sessões abertas perdem o acesso em até 5 minutos. Repetir não tem efeito.")
    @ApiResponses({
        @ApiResponse(responseCode = "200", description = "Situação atual"),
        @ApiResponse(responseCode = "400", description = "Identificador malformado",
                content = @Content(mediaType = PROBLEMA, schema = @Schema(implementation = ProblemResponse.class))),
        @ApiResponse(responseCode = "401", description = "Token ausente ou inválido",
                content = @Content(mediaType = PROBLEMA, schema = @Schema(implementation = ProblemResponse.class))),
        @ApiResponse(responseCode = "403", description = "Só o Gerente ativo da empresa",
                content = @Content(mediaType = PROBLEMA, schema = @Schema(implementation = ProblemResponse.class))),
        @ApiResponse(responseCode = "404", description = "Usuário inexistente ou de outra empresa",
                content = @Content(mediaType = PROBLEMA, schema = @Schema(implementation = ProblemResponse.class))),
        @ApiResponse(responseCode = "409", description = "O próprio usuário ou o último Gerente ativo",
                content = @Content(mediaType = PROBLEMA, schema = @Schema(implementation = ProblemResponse.class))),
        @ApiResponse(responseCode = "503", description = "Gestão de usuários indisponível; o registro de lançamentos continua",
                content = @Content(mediaType = PROBLEMA, schema = @Schema(implementation = ProblemResponse.class)))
    })
    UserResponse desabilitar(
            @PathVariable UUID userId, @Parameter(hidden = true) @AuthenticationPrincipal Jwt token) {
        return UserResponse.de(situacao.desabilitar(TokenClaims.usuario(token), userId));
    }

    @PostMapping("/{userId}/enable")
    @Operation(summary = "Reabilita com o mesmo perfil e senha (GERENTE)", operationId = "enableUser",
            description = "Repetir não tem efeito.")
    @ApiResponses({
        @ApiResponse(responseCode = "200", description = "Situação atual"),
        @ApiResponse(responseCode = "400", description = "Identificador malformado",
                content = @Content(mediaType = PROBLEMA, schema = @Schema(implementation = ProblemResponse.class))),
        @ApiResponse(responseCode = "401", description = "Token ausente ou inválido",
                content = @Content(mediaType = PROBLEMA, schema = @Schema(implementation = ProblemResponse.class))),
        @ApiResponse(responseCode = "403", description = "Só o Gerente ativo da empresa",
                content = @Content(mediaType = PROBLEMA, schema = @Schema(implementation = ProblemResponse.class))),
        @ApiResponse(responseCode = "404", description = "Usuário inexistente ou de outra empresa",
                content = @Content(mediaType = PROBLEMA, schema = @Schema(implementation = ProblemResponse.class))),
        @ApiResponse(responseCode = "503", description = "Gestão de usuários indisponível; o registro de lançamentos continua",
                content = @Content(mediaType = PROBLEMA, schema = @Schema(implementation = ProblemResponse.class)))
    })
    UserResponse reabilitar(
            @PathVariable UUID userId, @Parameter(hidden = true) @AuthenticationPrincipal Jwt token) {
        return UserResponse.de(situacao.reabilitar(TokenClaims.usuario(token), userId));
    }

    @PostMapping("/{userId}/temporary-password")
    @Operation(summary = "Gera nova senha provisória e encerra as sessões (GERENTE)",
            operationId = "createTemporaryPassword", description = "A senha anterior deixa de valer na hora.")
    @ApiResponses({
        @ApiResponse(responseCode = "200", description = "Senha exibida uma única vez"),
        @ApiResponse(responseCode = "400", description = "Identificador malformado",
                content = @Content(mediaType = PROBLEMA, schema = @Schema(implementation = ProblemResponse.class))),
        @ApiResponse(responseCode = "401", description = "Token ausente ou inválido",
                content = @Content(mediaType = PROBLEMA, schema = @Schema(implementation = ProblemResponse.class))),
        @ApiResponse(responseCode = "403", description = "Só o Gerente ativo da empresa",
                content = @Content(mediaType = PROBLEMA, schema = @Schema(implementation = ProblemResponse.class))),
        @ApiResponse(responseCode = "404", description = "Usuário inexistente ou de outra empresa",
                content = @Content(mediaType = PROBLEMA, schema = @Schema(implementation = ProblemResponse.class))),
        @ApiResponse(responseCode = "409", description = "O próprio usuário ou usuário desabilitado",
                content = @Content(mediaType = PROBLEMA, schema = @Schema(implementation = ProblemResponse.class))),
        @ApiResponse(responseCode = "503", description = "Gestão de usuários indisponível; o registro de lançamentos continua",
                content = @Content(mediaType = PROBLEMA, schema = @Schema(implementation = ProblemResponse.class)))
    })
    TemporaryPasswordResponse gerarSenha(
            @PathVariable UUID userId, @Parameter(hidden = true) @AuthenticationPrincipal Jwt token) {
        return TemporaryPasswordResponse.de(senha.executar(TokenClaims.usuario(token), userId));
    }
}
