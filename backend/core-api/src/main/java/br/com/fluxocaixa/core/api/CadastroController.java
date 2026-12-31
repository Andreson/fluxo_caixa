package br.com.fluxocaixa.core.api;

import br.com.fluxocaixa.core.infrastructure.persistence.CategoriaEntity;
import br.com.fluxocaixa.core.infrastructure.persistence.CategoriaRepository;
import br.com.fluxocaixa.core.infrastructure.persistence.MeioPagamentoRepository;
import br.com.fluxocaixa.core.infrastructure.security.TokenClaims;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.util.List;
import java.util.UUID;
import org.springframework.http.MediaType;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping(path = "/v1", produces = MediaType.APPLICATION_JSON_VALUE)
@Tag(name = "Cadastros", description = "Categorias e meios de pagamento usados nos lançamentos")
class CadastroController {

    private static final String PROBLEMA = MediaType.APPLICATION_PROBLEM_JSON_VALUE;

    private final CategoriaRepository categorias;
    private final MeioPagamentoRepository meios;

    CadastroController(CategoriaRepository categorias, MeioPagamentoRepository meios) {
        this.categorias = categorias;
        this.meios = meios;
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
