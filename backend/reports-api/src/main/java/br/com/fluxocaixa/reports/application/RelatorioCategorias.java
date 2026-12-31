package br.com.fluxocaixa.reports.application;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

public record RelatorioCategorias(Instant atualizadoAte, String fuso, List<Categoria> categorias) {

    public record Categoria(UUID id, String nome, BigDecimal entradas, BigDecimal saidas, long quantidade) {}
}
