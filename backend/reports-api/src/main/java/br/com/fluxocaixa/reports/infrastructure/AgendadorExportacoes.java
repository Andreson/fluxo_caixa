package br.com.fluxocaixa.reports.infrastructure;

import br.com.fluxocaixa.reports.application.usecases.ProcessarExportacoes;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBooleanProperty;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;

@Configuration
@EnableScheduling
@ConditionalOnBooleanProperty(name = "app.exportacao.agendamento", matchIfMissing = true)
class AgendadorExportacoes {

    private final ProcessarExportacoes exportacoes;

    AgendadorExportacoes(ProcessarExportacoes exportacoes) {
        this.exportacoes = exportacoes;
    }

    @Scheduled(fixedDelay = 2_000)
    void processar() {
        while (exportacoes.processarProximo()) {
            // Esvazia a fila sem esperar o próximo ciclo.
        }
    }

    @Scheduled(fixedDelay = 60_000)
    void apagarVencidas() {
        exportacoes.apagarVencidas();
    }
}
