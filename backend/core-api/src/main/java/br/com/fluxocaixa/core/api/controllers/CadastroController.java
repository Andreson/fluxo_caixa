package br.com.fluxocaixa.core.api.controllers;

import br.com.fluxocaixa.core.api.dto.CategoryRequest;
import br.com.fluxocaixa.core.api.dto.CategoryResponse;
import br.com.fluxocaixa.core.api.dto.PaymentMethodResponse;
import br.com.fluxocaixa.core.api.dto.ProblemResponse;
import br.com.fluxocaixa.core.application.usecases.ManterCategorias;
import br.com.fluxocaixa.core.infrastructure.persistence.entities.CategoriaEntity;
import br.com.fluxocaixa.core.infrastructure.persistence.repositories.CategoriaRepository;
import br.com.fluxocaixa.core.infrastructure.persistence.repositories.MeioPagamentoRepository;
import br.com.fluxocaixa.core.infrastructure.security.TokenClaims;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping(path = "/v1", produces = MediaType.APPLICATION_JSON_VALUE)
@Tag(name = "Cadastros", description = "Categorias e meios de pagamento usados nos lançamentos")
class CadastroController {

    private static final String PROBLEMA = MediaType.APPLICATION_PROBLEM_JSON_VALUE;

    private final CategoriaRepository categorias;
    private final MeioPagamentoRepository meios;
    private final ManterCategorias manter;

    CadastroController(CategoriaRepository categorias, MeioPagamentoRepository meios, ManterCategorias manter) {
        this.categorias = categorias;
        this.meios = meios;
        this.manter = manter;
    }

    @GetMapping("/categories")
    @Operation(summary = "Lista categorias (OPERADOR, GERENTE)", operationId = "listCategories")
    @ApiResponses({
        @ApiResponse(responseCode = "200", description = "Categorias da empresa, em ordem alfabética"),
        @ApiResponse(responseCode = "400", description = "Filtro inválido",
                content = @Content(mediaType = PROBLEMA, schema = @Schema(implementation = ProblemResponse.class))),
        @ApiResponse(responseCode = "401", description = "Token ausente ou inválido",
                content = @Content(mediaType = PROBLEMA, schema = @Schema(implementation = ProblemResponse.class))),
        @ApiResponse(responseCode = "403", description = "Perfil sem permissão",
                content = @Content(mediaType = PROBLEMA, schema = @Schema(implementation = ProblemResponse.class)))
    })
    List<CategoryResponse> categorias(
            @Parameter(description = "Filtra por situação; sem ele, lista todas")
            @RequestParam(required = false) Boolean active,
            @Parameter(hidden = true) @AuthenticationPrincipal Jwt token) {
        UUID empresaId = TokenClaims.usuario(token).empresaId();
        List<CategoriaEntity> encontradas = active == null
                ? categorias.findByEmpresaIdOrderByNome(empresaId)
                : categorias.findByEmpresaIdAndAtivoOrderByNome(empresaId, active);
        return encontradas.stream().map(CategoryResponse::de).toList();
    }

    @PostMapping(path = "/categories", consumes = MediaType.APPLICATION_JSON_VALUE)
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(summary = "Cria uma categoria (OPERADOR, GERENTE)", operationId = "createCategory")
    @ApiResponses({
        @ApiResponse(responseCode = "201", description = "Categoria criada"),
        @ApiResponse(responseCode = "400", description = "Requisição malformada",
                content = @Content(mediaType = PROBLEMA, schema = @Schema(implementation = ProblemResponse.class))),
        @ApiResponse(responseCode = "401", description = "Token ausente ou inválido",
                content = @Content(mediaType = PROBLEMA, schema = @Schema(implementation = ProblemResponse.class))),
        @ApiResponse(responseCode = "403", description = "Perfil sem permissão ou empresa inativa",
                content = @Content(mediaType = PROBLEMA, schema = @Schema(implementation = ProblemResponse.class))),
        @ApiResponse(responseCode = "409", description = "Nome já usado por categoria ativa ou inativa",
                content = @Content(mediaType = PROBLEMA, schema = @Schema(implementation = ProblemResponse.class)))
    })
    CategoryResponse criar(
            @Valid @RequestBody CategoryRequest corpo,
            @Parameter(hidden = true) @AuthenticationPrincipal Jwt token) {
        return CategoryResponse.de(manter.criar(TokenClaims.usuario(token), corpo.name()));
    }

    @PostMapping("/categories/{id}/deactivate")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Operation(summary = "Inativa uma categoria; repetir não tem efeito", operationId = "deactivateCategory")
    @ApiResponses({
        @ApiResponse(responseCode = "204", description = "Categoria inativa"),
        @ApiResponse(responseCode = "400", description = "Identificador malformado",
                content = @Content(mediaType = PROBLEMA, schema = @Schema(implementation = ProblemResponse.class))),
        @ApiResponse(responseCode = "401", description = "Token ausente ou inválido",
                content = @Content(mediaType = PROBLEMA, schema = @Schema(implementation = ProblemResponse.class))),
        @ApiResponse(responseCode = "403", description = "Perfil sem permissão ou empresa inativa",
                content = @Content(mediaType = PROBLEMA, schema = @Schema(implementation = ProblemResponse.class))),
        @ApiResponse(responseCode = "404", description = "Categoria inexistente ou de outra empresa",
                content = @Content(mediaType = PROBLEMA, schema = @Schema(implementation = ProblemResponse.class)))
    })
    void inativar(@PathVariable UUID id, @Parameter(hidden = true) @AuthenticationPrincipal Jwt token) {
        manter.inativar(TokenClaims.usuario(token), id);
    }

    @GetMapping("/payment-methods")
    @Operation(summary = "Lista fixa de meios de pagamento", operationId = "listPaymentMethods")
    @ApiResponses({
        @ApiResponse(responseCode = "200", description = "Meios de pagamento"),
        @ApiResponse(responseCode = "401", description = "Token ausente ou inválido",
                content = @Content(mediaType = PROBLEMA, schema = @Schema(implementation = ProblemResponse.class))),
        @ApiResponse(responseCode = "403", description = "Perfil sem permissão",
                content = @Content(mediaType = PROBLEMA, schema = @Schema(implementation = ProblemResponse.class)))
    })
    List<PaymentMethodResponse> meiosPagamento() {
        return meios.findAllByOrderByCodigo().stream().map(PaymentMethodResponse::de).toList();
    }
}
