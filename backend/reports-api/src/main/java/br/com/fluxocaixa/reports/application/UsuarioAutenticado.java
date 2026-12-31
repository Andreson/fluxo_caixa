package br.com.fluxocaixa.reports.application;

import java.util.UUID;

/** Identidade extraída do token; a empresa nunca vem da requisição. */
public record UsuarioAutenticado(UUID empresaId, String nome) {}
