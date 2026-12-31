package br.com.fluxocaixa.core.application.dto;

import java.util.UUID;

/** Dados para estornar um lançamento. */
public record ComandoEstorno(String chaveIdempotencia, UUID lancamentoId, String motivo) {}
