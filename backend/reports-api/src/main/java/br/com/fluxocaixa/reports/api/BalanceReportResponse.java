package br.com.fluxocaixa.reports.api;

import static io.swagger.v3.oas.annotations.media.Schema.RequiredMode.REQUIRED;

import br.com.fluxocaixa.reports.application.RelatorioSaldo;
import br.com.fluxocaixa.reports.application.RelatorioSaldo.Dia;
import br.com.fluxocaixa.reports.application.RelatorioSaldo.LancamentoTardio;
import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

@Schema(name = "BalanceReport", description = "Saldo por período")
record BalanceReportResponse(
        @Schema(requiredMode = REQUIRED) Freshness freshness,
        @Schema(requiredMode = REQUIRED, description = "Verdadeiro quando há filtro e, por isso, não há saldo")
        boolean filtered,
        @Schema(requiredMode = REQUIRED) List<Item> items) {

    private static final Duration ATRASO_MAXIMO = Duration.ofSeconds(60);

    enum Status {
        ATUALIZADO,
        INCOMPLETO
    }

    @Schema(name = "Freshness", description = "Até quando os lançamentos estão totalmente consolidados")
    record Freshness(
            @Schema(requiredMode = REQUIRED, description = "INCOMPLETO se houver pendência há mais de 60 s")
            Status status,
            @Schema(requiredMode = REQUIRED, nullable = true) @JsonProperty("updated_until") Instant updatedUntil,
            @Schema(requiredMode = REQUIRED, example = "America/Sao_Paulo") String timezone) {}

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

    static BalanceReportResponse de(RelatorioSaldo r, Instant agora) {
        boolean emDia = r.atualizadoAte() != null && !r.atualizadoAte().isBefore(agora.minus(ATRASO_MAXIMO));
        return new BalanceReportResponse(
                new Freshness(emDia ? Status.ATUALIZADO : Status.INCOMPLETO, r.atualizadoAte(), r.fuso()),
                false, r.dias().stream().map(BalanceReportResponse::item).toList());
    }

    private static Item item(Dia d) {
        return new Item(d.data(), d.data(), texto(d.abertura()), texto(d.entradas()), texto(d.saidas()),
                texto(d.entradas().subtract(d.saidas())), texto(d.fechamento()), d.quantidade(),
                !d.tardios().isEmpty(), d.tardios().stream().map(BalanceReportResponse::tardio).toList());
    }

    private static LateTransaction tardio(LancamentoTardio t) {
        return new LateTransaction(t.id(), t.tipo(), texto(t.valor()), t.data(), t.criadoEm());
    }

    private static String texto(BigDecimal valor) {
        return valor.setScale(2, RoundingMode.UNNECESSARY).toPlainString();
    }
}
