package br.com.fluxocaixa.reports.infrastructure.cache;

import br.com.fluxocaixa.reports.application.RelatorioSaldo;
import java.time.Duration;
import java.util.function.Supplier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.json.JsonMapper;

/** Cache de 10 s (D5). O Redis é opcional: em qualquer falha, a consulta segue para o MongoDB. */
@Component
public class RelatorioCache {

    private static final Duration VALIDADE = Duration.ofSeconds(10);
    private static final Logger LOG = LoggerFactory.getLogger(RelatorioCache.class);

    private final StringRedisTemplate redis;
    private final JsonMapper json;

    RelatorioCache(StringRedisTemplate redis, JsonMapper json) {
        this.redis = redis;
        this.json = json;
    }

    public RelatorioSaldo obter(String chave, Supplier<RelatorioSaldo> consulta) {
        try {
            String guardado = redis.opsForValue().get(chave);
            if (guardado != null) {
                return json.readValue(guardado, RelatorioSaldo.class);
            }
        } catch (DataAccessException | JacksonException e) {
            LOG.warn("Cache ignorado na leitura: {}", e.getClass().getSimpleName());
        }
        RelatorioSaldo relatorio = consulta.get();
        try {
            redis.opsForValue().set(chave, json.writeValueAsString(relatorio), VALIDADE);
        } catch (DataAccessException e) {
            LOG.warn("Cache ignorado na gravação: {}", e.getClass().getSimpleName());
        }
        return relatorio;
    }
}
