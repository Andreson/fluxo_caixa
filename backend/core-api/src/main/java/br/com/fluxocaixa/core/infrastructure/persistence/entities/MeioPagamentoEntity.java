package br.com.fluxocaixa.core.infrastructure.persistence.entities;

import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.util.UUID;

@Entity
@Table(name = "meio_pagamento")
public class MeioPagamentoEntity {

    @Id
    private UUID id;

    private String codigo;
    private String descricao;

    protected MeioPagamentoEntity() {}

    public UUID getId() {
        return id;
    }

    public String getCodigo() {
        return codigo;
    }

    public String getDescricao() {
        return descricao;
    }
}
