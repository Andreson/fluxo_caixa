package br.com.fluxocaixa.core.application;

import br.com.fluxocaixa.core.infrastructure.persistence.LancamentoEntity;

/** @param novo falso quando a solicitação é repetição de um registro já confirmado */
public record ResultadoRegistro(LancamentoEntity lancamento, boolean novo) {}
