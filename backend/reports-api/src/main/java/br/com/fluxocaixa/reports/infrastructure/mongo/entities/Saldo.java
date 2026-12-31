package br.com.fluxocaixa.reports.infrastructure.mongo.entities;

import java.math.BigDecimal;

/** Saldo de um dia, como foi lido da projeção. */
public record Saldo(
        BigDecimal abertura, BigDecimal entradas, BigDecimal saidas, BigDecimal fechamento, long quantidade) {}
