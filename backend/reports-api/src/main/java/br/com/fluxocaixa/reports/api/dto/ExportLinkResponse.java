package br.com.fluxocaixa.reports.api.dto;

import static io.swagger.v3.oas.annotations.media.Schema.RequiredMode.REQUIRED;

import br.com.fluxocaixa.reports.application.dto.LinkTemporario;
import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;
import java.net.URI;
import java.time.Instant;

@Schema(name = "ExportLink", description = "Quem tiver o endereço abre o arquivo, sem login, até o vencimento")
public record ExportLinkResponse(
        @Schema(requiredMode = REQUIRED, description = "Só leitura e só deste arquivo") URI url,
        @Schema(requiredMode = REQUIRED, description = "15 minutos após a conclusão; pedir de novo não prorroga")
        @JsonProperty("expires_at") Instant expiresAt) {

    public static ExportLinkResponse de(LinkTemporario link) {
        return new ExportLinkResponse(link.endereco(), link.expiraEm());
    }

    @Override
    public String toString() {
        return "ExportLinkResponse[" + expiresAt + "]";
    }
}
