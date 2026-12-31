package br.com.fluxocaixa.reports.infrastructure.cache;

import io.lettuce.core.ClientOptions;
import org.springframework.boot.data.redis.autoconfigure.LettuceClientOptionsBuilderCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
class RedisConfig {

    /** Sem conexão, falha na hora em vez de enfileirar o comando até o timeout. */
    @Bean
    LettuceClientOptionsBuilderCustomizer rejeitarSemConexao() {
        return opcoes -> opcoes.disconnectedBehavior(ClientOptions.DisconnectedBehavior.REJECT_COMMANDS);
    }
}
