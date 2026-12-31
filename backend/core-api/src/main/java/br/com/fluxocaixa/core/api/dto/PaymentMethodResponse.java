package br.com.fluxocaixa.core.api.dto;

import static io.swagger.v3.oas.annotations.media.Schema.RequiredMode.REQUIRED;

import br.com.fluxocaixa.core.infrastructure.persistence.entities.MeioPagamentoEntity;
import io.swagger.v3.oas.annotations.media.Schema;
import java.util.UUID;

@Schema(name = "PaymentMethod", description = "Meio de pagamento")
public record PaymentMethodResponse(
        @Schema(requiredMode = REQUIRED) UUID id,
        @Schema(requiredMode = REQUIRED, example = "PIX") String code,
        @Schema(requiredMode = REQUIRED, example = "PIX") String description) {

    public static PaymentMethodResponse de(MeioPagamentoEntity m) {
        return new PaymentMethodResponse(m.getId(), m.getCodigo(), m.getDescricao());
    }
}
