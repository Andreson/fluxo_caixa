package br.com.fluxocaixa.core.application;

import java.util.UUID;

/** Identidade extraída do token; a empresa nunca vem da requisição. */
public record UsuarioAutenticado(UUID empresaId, String nome, boolean gerente) {}
