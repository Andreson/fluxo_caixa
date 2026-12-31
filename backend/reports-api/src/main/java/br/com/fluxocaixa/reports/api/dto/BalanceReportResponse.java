package br.com.fluxocaixa.reports.api.dto;

import static br.com.fluxocaixa.reports.api.support.Dinheiro.texto;
import static io.swagger.v3.oas.annotations.media.Schema.RequiredMode.REQUIRED;

import br.com.fluxocaixa.reports.application.dto.RelatorioSaldo;
import br.com.fluxocaixa.reports.application.dto.RelatorioSaldo.LancamentoTardio;
import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

@Schema(name = "BalanceReport", description = "Saldo por período")
public record BalanceReportResponse(
        @Schema(requiredMode = REQUIRED) FreshnessResponse freshness,
        @Schema(requiredMode = REQUIRED, description = "Verdadeiro quando há filtro e, por isso, não há saldo")
        boolean filtered,
        @Schema(requiredMode = REQUIRED) List<Item> items) {

    @Schema(name = "BalanceItem")
    record Item(
            @Schema(requiredMode = REQUIRED) @JsonProperty("period_start") LocalDate periodStart,
            @Schema(requiredMode = REQUIRED) @JsonProperty("period_end") LocalDate periodEnd,
            @Schema(requiredMode = REQUIRED, nullable = true) @JsonProperty("opening_balance") String openingBalance,
            @Schema(requiredMode = REQUIRED) @JsonProperty("total_credits") String totalCredits,
            @Schema(requiredMode = REQUIRED) @JsonProperty("total_debits") String totalDebits,
            @Schema(requiredMode = REQUIRED) String net,
            @Schema(requiredMode = REQUIRED, nullable = true, example = "-30.00")
            @JsonProperty("closing_balance") String closingBalance,
            @Schema(requiredMode = REQUIRED) long count,
            @Schema(requiredMode = REQUIRED, description = "O saldo mudou depois do encerramento do dia")
            @JsonProperty("changed_after_close") boolean changedAfterClose,
            @Schema(description = "Lançamentos retroativos que mudaram o saldo do período")
            @JsonProperty("late_transactions") List<LateTransaction> lateTransactions) {}

    @Schema(name = "LateTransaction")
    record LateTransaction(
            UUID id,
            @Schema(allowableValues = {"ENTRADA", "SAIDA"}) String type,
            String amount,
            @JsonProperty("transaction_date") LocalDate transactionDate,
            @JsonProperty("created_at") Instant createdAt) {}

    public static BalanceReportResponse de(RelatorioSaldo r, Instant agora) {
        return new BalanceReportResponse(FreshnessResponse.de(r.atualizadoAte(), r.fuso(), agora),
                r.filtrado(), r.itens().stream().map(BalanceReportResponse::item).toList());
    }

    private static Item item(RelatorioSaldo.Item i) {
        return new Item(i.inicio(), i.fim(), texto(i.abertura()), texto(i.entradas()), texto(i.saidas()),
                texto(i.entradas().subtract(i.saidas())), texto(i.fechamento()), i.quantidade(),
                !i.tardios().isEmpty(), i.tardios().stream().map(BalanceReportResponse::tardio).toList());
    }

    private static LateTransaction tardio(LancamentoTardio t) {
        return new LateTransaction(t.id(), t.tipo(), texto(t.valor()), t.data(), t.criadoEm());
    }
}
