package br.com.fluxocaixa.reports.infrastructure.web;

import br.com.fluxocaixa.reports.infrastructure.web.model.Rastreamento;
import io.micrometer.tracing.Span;
import io.micrometer.tracing.TraceContext;
import io.micrometer.tracing.Tracer;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import org.slf4j.MDC;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpHeaders;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Define os identificadores de rastreamento (vinculados ao span ativo quando o tracing estiver ligado)
 * e proíbe cache das respostas. Roda após o ServerHttpObservationFilter e antes da segurança.
 */
@Component("rastreamentoFilter") // o nome padrão colide com um filtro do Spring MVC
@Order(Ordered.HIGHEST_PRECEDENCE + 10)
public class RequestContextFilter extends OncePerRequestFilter {

    private static final String HEADER_CORRELATION = "X-Correlation-Id";
    private static final String TRACE_ID = "trace_id";
    private static final String SPAN_ID = "span_id";
    private static final String TRACE_ID_ZERADO = "00000000000000000000000000000000";
    private static final String SPAN_ID_ZERADO = "0000000000000000";

    private final Tracer tracer;

    @Autowired
    public RequestContextFilter(ObjectProvider<Tracer> tracerProvider) {
        this(tracerProvider.getIfAvailable(() -> Tracer.NOOP));
    }

    RequestContextFilter(Tracer tracer) {
        this.tracer = tracer;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        Rastreamento rastreamento = Rastreamento.de(
                request.getHeader(HEADER_CORRELATION), traceparentAtivo(request));
        String[] partes = rastreamento.traceparent().split("-");
        MDC.put(Rastreamento.CORRELATION_ID, rastreamento.correlationId());
        MDC.put(Rastreamento.TRACEPARENT, rastreamento.traceparent());
        MDC.put(TRACE_ID, partes[1]);
        MDC.put(SPAN_ID, partes[2]);
        response.setHeader(HEADER_CORRELATION, rastreamento.correlationId());
        response.setHeader(HttpHeaders.CACHE_CONTROL, "no-store");
        try {
            chain.doFilter(request, response);
        } finally {
            MDC.remove(Rastreamento.CORRELATION_ID);
            MDC.remove(Rastreamento.TRACEPARENT);
            MDC.remove(TRACE_ID);
            MDC.remove(SPAN_ID);
        }
    }

    private String traceparentAtivo(HttpServletRequest request) {
        Span atual = tracer.currentSpan();
        if (atual != null && contextoValido(atual.context())) {
            TraceContext ctx = atual.context();
            String flag = Boolean.TRUE.equals(ctx.sampled()) ? "01" : "00";
            return "00-" + ctx.traceId() + "-" + ctx.spanId() + "-" + flag;
        }
        return request.getHeader(Rastreamento.TRACEPARENT);
    }

    private static boolean contextoValido(TraceContext ctx) {
        return ctx != null
                && ctx.traceId() != null && !ctx.traceId().isBlank() && !TRACE_ID_ZERADO.equals(ctx.traceId())
                && ctx.spanId() != null && !ctx.spanId().isBlank() && !SPAN_ID_ZERADO.equals(ctx.spanId());
    }
}
