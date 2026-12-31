package br.com.fluxocaixa.reports.domain.model;

public enum FormatoExportacao {
    CSV("csv", "text/csv; charset=utf-8"),
    PDF("pdf", "application/pdf");

    private final String extensao;
    private final String tipoDeConteudo;

    FormatoExportacao(String extensao, String tipoDeConteudo) {
        this.extensao = extensao;
        this.tipoDeConteudo = tipoDeConteudo;
    }

    public String extensao() {
        return extensao;
    }

    public String tipoDeConteudo() {
        return tipoDeConteudo;
    }
}
