package br.com.fluxocaixa.reports.infrastructure.pdf.model;

import br.com.fluxocaixa.reports.domain.model.Periodo;
import java.time.Instant;
import java.time.ZoneId;

/**
 * Identificação do documento.
 *
 * @param empresa nulo se o nome ainda não chegou ao lado de leitura
 * @param tipo {@code ENTRADA}, {@code SAIDA} ou nulo
 * @param categoria nome da categoria filtrada, ou nulo
 * @param meioPagamento descrição do meio filtrado, ou nulo
 * @param atualizadoAte nulo se nada foi consolidado
 */
public record CabecalhoPdf(
        String empresa, Periodo periodo, String tipo, String categoria, String meioPagamento, Instant atualizadoAte,
        Instant emitidoEm, String emitidoPor, ZoneId fuso) {}
