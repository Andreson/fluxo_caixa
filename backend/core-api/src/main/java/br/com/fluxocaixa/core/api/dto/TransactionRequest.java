package br.com.fluxocaixa.core.api.dto;

import br.com.fluxocaixa.core.api.support.TextoLivre;
import br.com.fluxocaixa.core.domain.model.TipoLancamento;
import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.time.LocalDate;
import java.util.UUID;

@Schema(description = "Dados de um novo lançamento")
public record TransactionRequest(
        @Schema(description = "ENTRADA para crédito, SAIDA para débito", example = "ENTRADA")
        @NotNull TipoLancamento type,

        @Schema(description = "Valor em reais, maior que zero, em texto para não perder precisão", example = "100.00")
        @NotNull
        @Pattern(regexp = "^[0-9]{1,13}(\\.[0-9]{1,2})?$", message = "deve ter até 13 dígitos e 2 casas decimais")
        String amount,

        @Schema(description = "De hoje até 7 dias atrás, no fuso da empresa", example = "2026-12-30")
        @JsonProperty("transaction_date") @NotNull LocalDate transactionDate,

        @JsonProperty("category_id") @NotNull UUID categoryId,

        @JsonProperty("payment_method_id") @NotNull UUID paymentMethodId,

        @Schema(description = "Opcional", example = "Venda de balcão")
        @Size(max = 200) @Pattern(regexp = TextoLivre.PADRAO, message = TextoLivre.MENSAGEM)
        String description) {}
