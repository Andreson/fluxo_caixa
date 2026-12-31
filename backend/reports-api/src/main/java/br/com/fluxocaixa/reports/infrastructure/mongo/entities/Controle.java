package br.com.fluxocaixa.reports.infrastructure.mongo.entities;

import java.time.Instant;

/** Até quando os lançamentos do comerciante foram aplicados. */
public record Controle(Instant atualizadoAte, String fuso) {}
