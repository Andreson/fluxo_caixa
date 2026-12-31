package br.com.fluxocaixa.consolidation;

import java.time.Clock;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.annotation.Bean;

@SpringBootApplication
public class ConsolidationApplication {

    public static void main(String[] args) {
        SpringApplication.run(ConsolidationApplication.class, args);
    }

    @Bean
    Clock relogio() {
        return Clock.systemUTC();
    }
}
