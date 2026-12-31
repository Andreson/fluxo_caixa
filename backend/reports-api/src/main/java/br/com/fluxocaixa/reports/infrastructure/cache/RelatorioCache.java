package br.com.fluxocaixa.reports.infrastructure.cache;

import java.time.Duration;
import java.util.function.Supplier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.json.JsonMapper;

/**
 * Cache de 10 s (D5). O Redis é opcional: em qualquer falha, a consulta segue para o MongoDB. Com
 * {@code CACHE_HABILITADO=false}, o Redis nem é contatado.
 */
@Component
public class RelatorioCache {

    private static final Duration VALIDADE = Duration.ofSeconds(10);
    /** Valor de application.yml quando REDIS_HOST não é informado. */
    private static final String SEM_HOST = "nao-configurado";
    private static final Logger LOG = LoggerFactory.getLogger(RelatorioCache.class);

    private final StringRedisTemplate redis;
    private final JsonMapper json;
    private final boolean habilitado;

    RelatorioCache(StringRedisTemplate redis, JsonMapper json,
            @Value("${app.cache.habilitado}") boolean habilitado,
            @Value("${spring.data.redis.host}") String host) {
        if (habilitado && SEM_HOST.equals(host)) {
            throw new IllegalStateException("Informe REDIS_HOST ou desligue o cache com CACHE_HABILITADO=false");
        }
        this.habilitado = habilitado;
        this.redis = redis;
        this.json = json;
    }

    public <T> T obter(String chave, Class<T> tipo, Supplier<T> consulta) {
        if (!habilitado) {
            return consulta.get();
        }
        try {
            String guardado = redis.opsForValue().get(chave);
            if (guardado != null) {
                return json.readValue(guardado, tipo);
            }
        } catch (DataAccessException | JacksonException e) {
            LOG.warn("Cache ignorado na leitura: {}", e.getClass().getSimpleName());
        }
        T relatorio = consulta.get();
        try {
            redis.opsForValue().set(chave, json.writeValueAsString(relatorio), VALIDADE);
        } catch (DataAccessException e) {
            LOG.warn("Cache ignorado na gravação: {}", e.getClass().getSimpleName());
        }
        return relatorio;
    }
}
