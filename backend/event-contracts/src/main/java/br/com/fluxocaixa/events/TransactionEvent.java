package br.com.fluxocaixa.events;

import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

/**
 * Lançamento ou estorno confirmado, com todos os dados de que a projeção precisa.
 *
 * @param valor texto com duas casas decimais, para não perder precisão
 * @param estornoDeId preenchido somente em {@link #REVERSED}
 */
public record TransactionEvent(
        UUID eventId,
        String eventType,
        int schemaVersion,
        String correlationId,
        UUID empresaId,
        String fusoHorario,
        long sequencia,
        UUID lancamentoId,
        UUID estornoDeId,
        Categoria categoria,
        MeioPagamento meioPagamento,
        String tipo,
        String status,
        String descricao,
        String valor,
        LocalDate dataLancamento,
        Instant criadoEm,
        String criadoPor) {

    public static final String RECORDED = "TransactionRecorded";
    public static final String REVERSED = "TransactionReversed";
    public static final int SCHEMA_VERSION = 1;

    public record Categoria(UUID id, String nome) {}

    public record MeioPagamento(String codigo, String descricao) {}
}
