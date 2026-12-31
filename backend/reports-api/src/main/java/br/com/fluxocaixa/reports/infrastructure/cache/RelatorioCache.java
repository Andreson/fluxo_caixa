package br.com.fluxocaixa.reports.infrastructure.cache;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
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
    private final Counter cacheHit;
    private final Counter cacheMiss;
    private final Counter cacheErroLeitura;
    private final Counter cacheErroGravacao;
    private final Counter cacheDesligado;

    RelatorioCache(StringRedisTemplate redis, JsonMapper json,
            @Value("${app.cache.habilitado}") boolean habilitado,
            @Value("${spring.data.redis.host}") String host,
            MeterRegistry metricas) {
        if (habilitado && SEM_HOST.equals(host)) {
            throw new IllegalStateException("Informe REDIS_HOST ou desligue o cache com CACHE_HABILITADO=false");
        }
        this.habilitado = habilitado;
        this.redis = redis;
        this.json = json;
        this.cacheHit = contador(metricas, "hit");
        this.cacheMiss = contador(metricas, "miss");
        this.cacheErroLeitura = contador(metricas, "erro_leitura");
        this.cacheErroGravacao = contador(metricas, "erro_gravacao");
        this.cacheDesligado = contador(metricas, "desligado");
    }

    public <T> T obter(String chave, Class<T> tipo, Supplier<T> consulta) {
        if (!habilitado) {
            cacheDesligado.increment();
            return consulta.get();
        }
        boolean erroLeitura = false;
        try {
            String guardado = redis.opsForValue().get(chave);
            if (guardado != null) {
                T lido = json.readValue(guardado, tipo);
                cacheHit.increment();
                return lido;
            }
        } catch (DataAccessException | JacksonException e) {
            erroLeitura = true;
            cacheErroLeitura.increment();
            LOG.warn("Cache ignorado na leitura: {}", e.getClass().getSimpleName());
        }
        if (!erroLeitura) {
            cacheMiss.increment();
        }
        T relatorio = consulta.get();
        try {
            redis.opsForValue().set(chave, json.writeValueAsString(relatorio), VALIDADE);
        } catch (DataAccessException e) {
            cacheErroGravacao.increment();
            LOG.warn("Cache ignorado na gravação: {}", e.getClass().getSimpleName());
        }
        return relatorio;
    }

    private static Counter contador(MeterRegistry metricas, String resultado) {
        return Counter.builder("relatorio.cache")
                .description("Acessos ao cache de relatórios por resultado")
                .tag("resultado", resultado)
                .register(metricas);
    }
}
