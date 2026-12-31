package br.com.fluxocaixa.reports.infrastructure.cache;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.time.Duration;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import tools.jackson.databind.json.JsonMapper;

class RelatorioCacheTest {

    private final StringRedisTemplate redis = mock();
    private final AtomicInteger consultas = new AtomicInteger();

    @Test
    void desligadoSempreConsultaENuncaContataORedis() {
        RelatorioCache cache = cache(false, "nao-configurado");

        assertThat(cache.obter("chave", Integer.class, consultas::incrementAndGet)).isEqualTo(1);
        assertThat(cache.obter("chave", Integer.class, consultas::incrementAndGet)).isEqualTo(2);
        verifyNoInteractions(redis);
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
    }

    @Test
    void ligadoSemEnderecoDoRedisNaoInicia() {
        assertThatIllegalStateException().isThrownBy(() -> cache(true, "nao-configurado"))
                .withMessageContaining("REDIS_HOST");
    }

    private RelatorioCache cache(boolean habilitado, String host) {
        return new RelatorioCache(redis, JsonMapper.builder().build(), habilitado, host);
    }
}
