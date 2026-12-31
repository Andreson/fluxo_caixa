package br.com.fluxocaixa.reports.infrastructure.web;

import br.com.fluxocaixa.reports.infrastructure.web.model.Rastreamento;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import org.slf4j.MDC;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpHeaders;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

/** Define os identificadores de rastreamento e proíbe cache das respostas. Roda antes da segurança. */
@Component("rastreamentoFilter") // o nome padrão colide com um filtro do Spring MVC
@Order(Ordered.HIGHEST_PRECEDENCE)
public class RequestContextFilter extends OncePerRequestFilter {

    private static final String HEADER_CORRELATION = "X-Correlation-Id";

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        Rastreamento rastreamento = Rastreamento.de(
                request.getHeader(HEADER_CORRELATION), request.getHeader(Rastreamento.TRACEPARENT));
        MDC.put(Rastreamento.CORRELATION_ID, rastreamento.correlationId());
        MDC.put(Rastreamento.TRACEPARENT, rastreamento.traceparent());
        response.setHeader(HEADER_CORRELATION, rastreamento.correlationId());
        response.setHeader(HttpHeaders.CACHE_CONTROL, "no-store");
        try {
            chain.doFilter(request, response);
        } finally {
            MDC.remove(Rastreamento.CORRELATION_ID);
            MDC.remove(Rastreamento.TRACEPARENT);
        }
    }
}
