package br.com.fluxocaixa.reports.infrastructure.cache;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.time.Duration;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.springframework.dao.QueryTimeoutException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import tools.jackson.databind.json.JsonMapper;

class RelatorioCacheTest {

    private final StringRedisTemplate redis = mock();
    private final AtomicInteger consultas = new AtomicInteger();
    private final SimpleMeterRegistry metricas = new SimpleMeterRegistry();

    @Test
    void desligadoSempreConsultaENuncaContataORedis() {
        RelatorioCache cache = cache(false, "nao-configurado");

        assertThat(cache.obter("chave", Integer.class, consultas::incrementAndGet)).isEqualTo(1);
        assertThat(cache.obter("chave", Integer.class, consultas::incrementAndGet)).isEqualTo(2);
        verifyNoInteractions(redis);
        assertThat(metricas.get("relatorio.cache").tag("resultado", "desligado").counter().count()).isEqualTo(2);
    }

    @Test
    void ligadoUsaOValorGuardado() {
        ValueOperations<String, String> valores = mock();
        when(redis.opsForValue()).thenReturn(valores);
        when(valores.get("chave")).thenReturn(null, "1");
        RelatorioCache cache = cache(true, "redis");

        assertThat(cache.obter("chave", Integer.class, consultas::incrementAndGet)).isEqualTo(1);
        assertThat(cache.obter("chave", Integer.class, consultas::incrementAndGet)).isEqualTo(1);
        assertThat(consultas).hasValue(1);
        verify(valores).set(eq("chave"), any(), eq(Duration.ofSeconds(10)));
        assertThat(metricas.get("relatorio.cache").tag("resultado", "miss").counter().count()).isEqualTo(1);
        assertThat(metricas.get("relatorio.cache").tag("resultado", "hit").counter().count()).isEqualTo(1);
    }

    @Test
    void contabilizaErrosDeLeituraEGravacao() {
        ValueOperations<String, String> valores = mock();
        when(redis.opsForValue()).thenReturn(valores);
        when(valores.get("chave")).thenThrow(new QueryTimeoutException("timeout"));
        doThrow(new QueryTimeoutException("timeout")).when(valores).set(eq("chave"), any(), eq(Duration.ofSeconds(10)));
        RelatorioCache cache = cache(true, "redis");

        assertThat(cache.obter("chave", Integer.class, consultas::incrementAndGet)).isEqualTo(1);
        assertThat(metricas.get("relatorio.cache").tag("resultado", "erro_leitura").counter().count()).isEqualTo(1);
        assertThat(metricas.get("relatorio.cache").tag("resultado", "erro_gravacao").counter().count()).isEqualTo(1);
        assertThat(metricas.find("relatorio.cache").tag("resultado", "miss").counter().count()).isZero();
    }

    @Test
    void ligadoSemEnderecoDoRedisNaoInicia() {
        assertThatIllegalStateException().isThrownBy(() -> cache(true, "nao-configurado"))
                .withMessageContaining("REDIS_HOST");
    }

    private RelatorioCache cache(boolean habilitado, String host) {
        return new RelatorioCache(redis, JsonMapper.builder().build(), habilitado, host, metricas);
    }
}
