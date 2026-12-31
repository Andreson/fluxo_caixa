package br.com.fluxocaixa.reports.application.dto;

import br.com.fluxocaixa.reports.domain.model.Filtro;
import br.com.fluxocaixa.reports.domain.model.FormatoExportacao;
import br.com.fluxocaixa.reports.domain.model.Periodo;
import java.time.Instant;
import java.util.UUID;

/**
 * @param posseAte até quando a instância que reservou o job pode concluí-lo
 * @param tentativas quantas vezes o job foi reservado
 */
public record JobExportacao(
        UUID id, UUID empresaId, String solicitadoPor, Status status, Periodo periodo, Filtro filtro,
        FormatoExportacao formato, Instant posseAte, int tentativas, Instant expiraEm) {

    public enum Status {
        PENDENTE,
        PROCESSANDO,
        CONCLUIDA,
        FALHOU,
        EXPIRADA
    }

    /** Definido pelo servidor; nunca usa texto do usuário. */
    public String chaveArquivo() {
        return "exportacoes/%s/%s.%s".formatted(empresaId, id, formato.extensao());
    }

    /** O prazo vale mesmo antes de o agendador apagar o arquivo. */
    public Status situacao(Instant agora) {
        return status == Status.CONCLUIDA && !agora.isBefore(expiraEm) ? Status.EXPIRADA : status;
    }
}
