package br.com.fluxocaixa.relay.application.usecases;

import br.com.fluxocaixa.relay.application.dto.TipoOutbox;
import org.springframework.context.SmartLifecycle;

/**
 * Forma de descobrir os eventos a publicar. A publicação em si é sempre de {@link PublicarOutbox}, para que
 * todos os modos tenham as mesmas mensagens e garantias. Inicia e para junto com a aplicação.
 */
public interface EstrategiaOutbox extends SmartLifecycle {

    TipoOutbox tipo();

    /** @return falso se não está conseguindo descobrir eventos */
    boolean pronta();
}
