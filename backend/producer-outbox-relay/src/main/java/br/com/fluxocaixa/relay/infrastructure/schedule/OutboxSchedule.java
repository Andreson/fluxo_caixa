package br.com.fluxocaixa.relay.infrastructure.schedule;

import br.com.fluxocaixa.relay.application.dto.TipoOutbox;
import br.com.fluxocaixa.relay.application.usecases.EstrategiaOutbox;
import br.com.fluxocaixa.relay.application.usecases.PublicarOutbox;
import java.time.Duration;
import java.util.concurrent.ScheduledFuture;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.TaskScheduler;

/** Procura eventos pendentes a cada segundo. */
public class OutboxSchedule implements EstrategiaOutbox {

    private static final Duration INTERVALO = Duration.ofSeconds(1);
    private static final Logger LOG = LoggerFactory.getLogger(OutboxSchedule.class);

    private final PublicarOutbox publicar;
    private final TaskScheduler agendador;
    private volatile ScheduledFuture<?> tarefa;
    private volatile boolean pronta;

    public OutboxSchedule(PublicarOutbox publicar, TaskScheduler agendador) {
        this.publicar = publicar;
        this.agendador = agendador;
    }

    @Override
    public TipoOutbox tipo() {
        return TipoOutbox.SCHEDULE;
    }

    @Override
    public boolean pronta() {
        return pronta;
    }

    @Override
    public synchronized void start() {
        if (tarefa == null) {
            tarefa = agendador.scheduleWithFixedDelay(this::ciclo, INTERVALO);
        }
    }

    @Override
    public synchronized void stop() {
        if (tarefa != null) {
            tarefa.cancel(false);
            tarefa = null;
            pronta = false;
        }
    }

    @Override
    public boolean isRunning() {
        return tarefa != null;
    }

    private void ciclo() {
        try {
            while (publicar.executar() && isRunning()) {
                // Esvazia o acúmulo sem esperar o próximo ciclo.
            }
            pronta = isRunning();
        } catch (RuntimeException e) {
            pronta = false;
            LOG.warn("Falha ao buscar eventos pendentes: {}", e.getClass().getSimpleName());
        }
    }
}
