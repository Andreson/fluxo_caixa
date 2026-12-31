package br.com.fluxocaixa.core.infrastructure.persistence.entities;

import br.com.fluxocaixa.core.domain.model.Lancamento;
import br.com.fluxocaixa.core.domain.model.StatusLancamento;
import br.com.fluxocaixa.core.domain.model.TipoLancamento;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.PostLoad;
import jakarta.persistence.PostPersist;
import jakarta.persistence.Table;
import jakarta.persistence.Transient;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;
import org.springframework.data.domain.Persistable;

/** Imutável após a gravação; no banco, uma trigger garante a regra. */
@Entity
@Table(name = "lancamento_caixa")
public class LancamentoEntity implements Persistable<UUID> {

    @Id
    private UUID id;

    @Column(updatable = false)
    private UUID empresaId;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "categoria_id", updatable = false)
    private CategoriaEntity categoria;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "meio_pagamento_id", updatable = false)
    private MeioPagamentoEntity meioPagamento;

    @Column(updatable = false)
    private long sequencia;

    @Enumerated(EnumType.STRING)
    @Column(updatable = false)
    private TipoLancamento tipo;

    @Enumerated(EnumType.STRING)
    private StatusLancamento status;

    @Column(updatable = false, precision = 15, scale = 2)
    private BigDecimal valor;

    @Column(updatable = false)
    private LocalDate dataLancamento;

    @Column(updatable = false)
    private String descricao;

    @Column(updatable = false)
    private UUID estornoDeId;

    @Column(updatable = false)
    private String motivoEstorno;

    @Column(updatable = false)
    private String chaveIdempotencia;

    @Column(updatable = false)
    private String hashRequisicao;

    @Column(updatable = false)
    private Instant criadoEm;

    @Column(updatable = false)
    private String criadoPor;

    @Transient
    private boolean novo;

    protected LancamentoEntity() {}

    public LancamentoEntity(
            UUID id, UUID empresaId, long sequencia, Lancamento dados, CategoriaEntity categoria,
            MeioPagamentoEntity meioPagamento, UUID estornoDeId, String motivoEstorno,
            String chaveIdempotencia, String hashRequisicao, Instant criadoEm, String criadoPor) {
        this.id = id;
        this.empresaId = empresaId;
        this.sequencia = sequencia;
        this.tipo = dados.tipo();
        this.status = dados.status();
        this.valor = dados.valor();
        this.dataLancamento = dados.data();
        this.descricao = dados.descricao();
        this.categoria = categoria;
        this.meioPagamento = meioPagamento;
        this.estornoDeId = estornoDeId;
        this.motivoEstorno = motivoEstorno;
        this.chaveIdempotencia = chaveIdempotencia;
        this.hashRequisicao = hashRequisicao;
        this.criadoEm = criadoEm;
        this.criadoPor = criadoPor;
        this.novo = true;
    }

    public Lancamento dados() {
        return new Lancamento(tipo, status, valor, dataLancamento, descricao);
    }

    /** Única mudança permitida; as demais colunas não são atualizáveis. */
    public void marcarEstornado() {
        status = StatusLancamento.ESTORNADO;
    }

    @PostLoad
    @PostPersist
    void marcarGravado() {
        novo = false;
    }

    @Override
    public UUID getId() {
        return id;
    }

    @Override
    public boolean isNew() {
        return novo;
    }

    public UUID getEmpresaId() {
        return empresaId;
    }

    public CategoriaEntity getCategoria() {
        return categoria;
    }

    public MeioPagamentoEntity getMeioPagamento() {
        return meioPagamento;
    }

    public long getSequencia() {
        return sequencia;
    }

    public TipoLancamento getTipo() {
        return tipo;
    }

    public StatusLancamento getStatus() {
        return status;
    }

    public BigDecimal getValor() {
        return valor;
    }

    public LocalDate getDataLancamento() {
        return dataLancamento;
    }

    public String getDescricao() {
        return descricao;
    }

    public UUID getEstornoDeId() {
        return estornoDeId;
    }

    public String getMotivoEstorno() {
        return motivoEstorno;
    }

    public String getHashRequisicao() {
        return hashRequisicao;
    }

    public Instant getCriadoEm() {
        return criadoEm;
    }

    public String getCriadoPor() {
        return criadoPor;
    }
}
