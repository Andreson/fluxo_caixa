package br.com.fluxocaixa.core.api;

import static io.swagger.v3.oas.annotations.media.Schema.RequiredMode.REQUIRED;

import br.com.fluxocaixa.core.domain.StatusLancamento;
import br.com.fluxocaixa.core.domain.TipoLancamento;
import br.com.fluxocaixa.core.infrastructure.persistence.LancamentoEntity;
import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

@Schema(name = "Transaction", description = "Lançamento registrado")
record TransactionResponse(
        @Schema(requiredMode = REQUIRED) UUID id,
        @Schema(requiredMode = REQUIRED) TipoLancamento type,
        @Schema(requiredMode = REQUIRED) StatusLancamento status,
        @Schema(requiredMode = REQUIRED, example = "100.00") String amount,
        @Schema(requiredMode = REQUIRED) @JsonProperty("transaction_date") LocalDate transactionDate,
        @Schema(requiredMode = REQUIRED) CategoryResponse category,
        @Schema(requiredMode = REQUIRED) @JsonProperty("payment_method") PaymentMethodResponse paymentMethod,
        @Schema(nullable = true) String description,
        @Schema(nullable = true, description = "Lançamento original, quando este é um estorno")
        @JsonProperty("reversal_of_id") UUID reversalOfId,
        @Schema(nullable = true) @JsonProperty("reversal_reason") String reversalReason,
        @Schema(requiredMode = REQUIRED) @JsonProperty("created_at") Instant createdAt,
        @Schema(requiredMode = REQUIRED) @JsonProperty("created_by") String createdBy) {

    static TransactionResponse de(LancamentoEntity l) {
        return new TransactionResponse(
                l.getId(), l.getTipo(), l.getStatus(), l.getValor().toPlainString(), l.getDataLancamento(),
                CategoryResponse.de(l.getCategoria()), PaymentMethodResponse.de(l.getMeioPagamento()),
                l.getDescricao(), l.getEstornoDeId(), l.getMotivoEstorno(), l.getCriadoEm(), l.getCriadoPor());
    }
}
