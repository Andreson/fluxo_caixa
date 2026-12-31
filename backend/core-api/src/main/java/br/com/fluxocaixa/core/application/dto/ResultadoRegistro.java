package br.com.fluxocaixa.core.application.dto;

import br.com.fluxocaixa.core.infrastructure.persistence.entities.LancamentoEntity;

/** @param novo falso quando a solicitação é repetição de um registro já confirmado */
public record ResultadoRegistro(LancamentoEntity lancamento, boolean novo) {}
