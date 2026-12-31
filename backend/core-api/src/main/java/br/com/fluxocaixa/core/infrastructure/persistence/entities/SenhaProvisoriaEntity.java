package br.com.fluxocaixa.core.infrastructure.persistence.entities;

import java.time.Instant;
import java.util.UUID;

/** Linha de {@code senha_provisoria}, sem a senha. */
public record SenhaProvisoriaEntity(UUID id, UUID usuarioId, UUID empresaId, String geradaPor, Instant geradaEm) {}
