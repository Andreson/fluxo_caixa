package br.com.fluxocaixa.core.application.dto;

import br.com.fluxocaixa.core.domain.model.TipoLancamento;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;

/** Dados para registrar um lançamento. */
public record ComandoRegistro(
        String chaveIdempotencia, TipoLancamento tipo, BigDecimal valor, LocalDate data,
        UUID categoriaId, UUID meioPagamentoId, String descricao) {}
