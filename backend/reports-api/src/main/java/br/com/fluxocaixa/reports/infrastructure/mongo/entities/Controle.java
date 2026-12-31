package br.com.fluxocaixa.reports.infrastructure.mongo.entities;

import java.time.Instant;

/**
 * Até quando os lançamentos do comerciante foram aplicados.
 *
 * @param razaoSocial nulo enquanto o lado de escrita não a informar
 */
public record Controle(Instant atualizadoAte, String fuso, String razaoSocial) {}
