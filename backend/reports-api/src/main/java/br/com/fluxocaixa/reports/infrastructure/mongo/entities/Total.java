package br.com.fluxocaixa.reports.infrastructure.mongo.entities;

import java.math.BigDecimal;

/** @param chave dia ou categoria, conforme a consulta */
public record Total(String chave, String nomeCategoria, boolean entrada, BigDecimal valor, long quantidade) {}
