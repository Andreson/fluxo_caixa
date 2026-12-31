package br.com.fluxocaixa.core.infrastructure.persistence.entities;

import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.ZoneId;
import java.util.UUID;

@Entity
@Table(name = "empresa")
public class EmpresaEntity {

    @Id
    private UUID id;

    private String fusoHorario;
    private boolean ativo;

    protected EmpresaEntity() {}

    public UUID getId() {
        return id;
    }

    public ZoneId getFuso() {
        return ZoneId.of(fusoHorario);
    }

    public boolean isAtivo() {
        return ativo;
    }
}
