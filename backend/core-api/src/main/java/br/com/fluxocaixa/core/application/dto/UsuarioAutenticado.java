package br.com.fluxocaixa.core.application.dto;

import java.util.UUID;

/**
 * Identidade extraída do token; a empresa nunca vem da requisição.
 *
 * @param id identificador no provedor de identidade; nulo se o token não trouxer um UUID
 */
public record UsuarioAutenticado(UUID empresaId, String nome, boolean gerente, UUID id) {}
