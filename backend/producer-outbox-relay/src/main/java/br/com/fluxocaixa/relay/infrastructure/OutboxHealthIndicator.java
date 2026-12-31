package br.com.fluxocaixa.relay.infrastructure;

import br.com.fluxocaixa.relay.application.usecases.EstrategiaOutbox;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.health.contributor.Health;
import org.springframework.boot.health.contributor.HealthIndicator;
import org.springframework.stereotype.Component;

/** Faz parte da prontidão: indica se o modo ativo consegue descobrir eventos. */
@Component
class OutboxHealthIndicator implements HealthIndicator {

    private final ObjectProvider<EstrategiaOutbox> estrategia;

    OutboxHealthIndicator(ObjectProvider<EstrategiaOutbox> estrategia) {
        this.estrategia = estrategia;
    }

    @Override
    public Health health() {
        EstrategiaOutbox atual = estrategia.getIfAvailable();
        if (atual == null) {
            return Health.up().build();
        }
        return (atual.pronta() ? Health.up() : Health.down()).withDetail("modo", atual.tipo()).build();
    }
}
