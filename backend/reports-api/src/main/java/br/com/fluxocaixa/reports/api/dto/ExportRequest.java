package br.com.fluxocaixa.reports.api.dto;

import static io.swagger.v3.oas.annotations.media.Schema.RequiredMode.REQUIRED;

import br.com.fluxocaixa.reports.domain.model.Filtro;
import br.com.fluxocaixa.reports.domain.model.FormatoExportacao;
import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import java.time.LocalDate;
import java.util.UUID;

@Schema(name = "ExportRequest", description = "Período de até 90 dias e filtros opcionais")
public record ExportRequest(
        @Schema(requiredMode = REQUIRED, example = "2026-12-01") @NotNull(message = "é obrigatória")
        @JsonProperty("start_date") LocalDate startDate,
        @Schema(requiredMode = REQUIRED, example = "2026-12-30") @NotNull(message = "é obrigatória")
        @JsonProperty("end_date") LocalDate endDate,
        @Schema(nullable = true) TransactionType type,
        @Schema(nullable = true) @JsonProperty("category_id") UUID categoryId,
        @Schema(nullable = true, example = "PIX") @Pattern(regexp = CODIGO, message = "tem formato inválido")
        @JsonProperty("payment_method_code") String paymentMethodCode,
        @Schema(nullable = true, defaultValue = "CSV", description = "O PDF é baixado por link temporário")
        FormatoExportacao format) {

    public static final String CODIGO = "[A-Z][A-Z0-9_]{0,29}";

    public enum TransactionType {
        ENTRADA,
        SAIDA
    }

    public FormatoExportacao formato() {
        return format == null ? FormatoExportacao.CSV : format;
    }

    public Filtro filtro() {
        return filtro(type, categoryId, paymentMethodCode);
    }

    public static Filtro filtro(TransactionType tipo, UUID categoria, String meio) {
        return new Filtro(tipo == null ? null : tipo.name(), categoria, meio);
    }
}
