package br.com.fluxocaixa.reports.application.exceptions;

/** O arquivo não pode ser baixado na situação atual do job. */
public class ExportacaoIndisponivelException extends RuntimeException {

    private final boolean expirada;

    public ExportacaoIndisponivelException(boolean expirada) {
        super(expirada ? "O prazo de download terminou. Solicite a exportação novamente."
                : "A exportação ainda não foi concluída ou falhou. Consulte a situação.");
        this.expirada = expirada;
    }

    public boolean expirada() {
        return expirada;
    }
}
