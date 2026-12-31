package br.com.fluxocaixa.reports.infrastructure.web.model;

import java.util.HexFormat;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import java.util.regex.Pattern;
import org.slf4j.MDC;

/** Identificadores da requisição corrente, mantidos no MDC para logs, eventos e erros. */
public record Rastreamento(String correlationId, String traceparent) {

    public static final String CORRELATION_ID = "correlation_id";
    public static final String TRACEPARENT = "traceparent";
    private static final Pattern CORRELATION_VALIDO = Pattern.compile("[A-Za-z0-9._-]{1,64}");
    private static final Pattern TRACEPARENT_VALIDO =
            Pattern.compile("00-(?!0{32})[0-9a-f]{32}-(?!0{16})[0-9a-f]{16}-[0-9a-f]{2}");

    /** Valores ausentes ou malformados são substituídos: eles chegam a logs e headers. */
    public static Rastreamento de(String correlationId, String traceparent) {
        return new Rastreamento(
                correlationId != null && CORRELATION_VALIDO.matcher(correlationId).matches()
                        ? correlationId : UUID.randomUUID().toString(),
                traceparent != null && TRACEPARENT_VALIDO.matcher(traceparent).matches()
                        ? traceparent : novoTraceparent());
    }

    /** Fora de uma requisição HTTP, gera identificadores novos. */
    public static Rastreamento atual() {
        return de(MDC.get(CORRELATION_ID), MDC.get(TRACEPARENT));
    }

    private static String novoTraceparent() {
        String traceId = UUID.randomUUID().toString().replace("-", "");
        long spanId = ThreadLocalRandom.current().nextLong(1, Long.MAX_VALUE);
        return "00-" + traceId + "-" + HexFormat.of().toHexDigits(spanId) + "-01";
    }
}
