package br.com.fluxocaixa.core.infrastructure;

import br.com.fluxocaixa.core.application.exceptions.ProvedorIndisponivelException;
import br.com.fluxocaixa.core.application.usecases.VencerSenhasProvisorias;
import java.util.concurrent.TimeUnit;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBooleanProperty;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;

/** Uma falha deixa a senha pendente, e a próxima execução tenta de novo. */
@Configuration
@EnableScheduling
@ConditionalOnBooleanProperty(name = "app.identidade.agendamento", matchIfMissing = true)
class AgendadorSenhas {

    private static final Logger LOG = LoggerFactory.getLogger(AgendadorSenhas.class);

    private final VencerSenhasProvisorias vencer;

    AgendadorSenhas(VencerSenhasProvisorias vencer) {
        this.vencer = vencer;
    }

    /** O mesmo intervalo de {@link VencerSenhasProvisorias#INTERVALO}. */
    @Scheduled(initialDelay = 1, fixedDelay = 5, timeUnit = TimeUnit.MINUTES)
    void executar() {
        try {
            while (vencer.processarProxima()) {
                // Esvazia a fila sem esperar o próximo ciclo.
            }
        } catch (ProvedorIndisponivelException e) {
            LOG.warn("Senhas provisórias a vencer aguardam o provedor de identidade");
        }
    }
}
