package br.com.fluxocaixa.reports.api.dto;

import static io.swagger.v3.oas.annotations.media.Schema.RequiredMode.REQUIRED;

import br.com.fluxocaixa.reports.api.support.Dinheiro;
import br.com.fluxocaixa.reports.application.dto.RelatorioCategorias;
import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

@Schema(name = "CategoryReport", description = "Totais do período por categoria")
public record CategoryReportResponse(
        @Schema(requiredMode = REQUIRED) FreshnessResponse freshness,
        @Schema(requiredMode = REQUIRED) List<Item> items) {

    @Schema(name = "CategoryItem")
    record Item(
            @Schema(requiredMode = REQUIRED) @JsonProperty("category_id") UUID categoryId,
            @Schema(requiredMode = REQUIRED) @JsonProperty("category_name") String categoryName,
            @Schema(requiredMode = REQUIRED) @JsonProperty("total_credits") String totalCredits,
            @Schema(requiredMode = REQUIRED) @JsonProperty("total_debits") String totalDebits,
            @Schema(requiredMode = REQUIRED, example = "-30.00") String net,
            @Schema(requiredMode = REQUIRED) long count) {}

    public static CategoryReportResponse de(RelatorioCategorias r, Instant agora) {
        return new CategoryReportResponse(FreshnessResponse.de(r.atualizadoAte(), r.fuso(), agora),
                r.categorias().stream().map(c -> new Item(c.id(), c.nome(), Dinheiro.texto(c.entradas()),
                        Dinheiro.texto(c.saidas()), Dinheiro.texto(c.entradas().subtract(c.saidas())),
                        c.quantidade())).toList());
    }
}
