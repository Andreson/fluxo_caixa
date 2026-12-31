package br.com.fluxocaixa.reports.domain.model;

import java.util.UUID;

/** Recorte da consulta. Campos nulos não filtram; os demais se combinam. */
public record Filtro(String tipo, UUID categoriaId, String meioPagamento) {

    public static final Filtro NENHUM = new Filtro(null, null, null);

    public boolean ativo() {
        return !equals(NENHUM);
    }
}
