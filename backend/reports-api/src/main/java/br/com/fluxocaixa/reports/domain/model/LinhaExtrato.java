package br.com.fluxocaixa.reports.domain.model;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

/** @param registradoEm horário no fuso da empresa */
public record LinhaExtrato(
        String id, LocalDate data, String tipo, String categoria, String meioPagamento, String descricao,
        BigDecimal valor, String status, LocalDateTime registradoEm, String registradoPor, String estornoDeId) {}
