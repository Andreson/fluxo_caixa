package br.com.fluxocaixa.core.infrastructure.persistence.entities;

import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.util.UUID;

@Entity
@Table(name = "categoria")
public class CategoriaEntity {

    @Id
    private UUID id;

    private UUID empresaId;
    private String nome;
    private boolean ativo;

    protected CategoriaEntity() {}

    public UUID getId() {
        return id;
    }

    public String getNome() {
        return nome;
    }

    public boolean isAtivo() {
        return ativo;
    }
}
