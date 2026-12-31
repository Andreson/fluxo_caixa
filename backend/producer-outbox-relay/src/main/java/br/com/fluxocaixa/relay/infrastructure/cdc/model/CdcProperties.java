package br.com.fluxocaixa.relay.infrastructure.cdc.model;

/** Lidas somente quando OUTBOX_TYPE=CDC. */
public record CdcProperties(String url, String usuario, String senha) {

    public CdcProperties {
        if (senha == null || senha.isBlank()) {
            throw new IllegalArgumentException("OUTBOX_TYPE=CDC exige OUTBOX_CDC_DB_PASSWORD");
        }
    }

    /** Não expõe a senha. */
    @Override
    public String toString() {
        return "CdcProperties[usuario=" + usuario + "]";
    }
}
