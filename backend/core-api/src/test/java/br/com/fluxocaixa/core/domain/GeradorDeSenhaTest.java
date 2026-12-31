package br.com.fluxocaixa.core.domain;

import static org.assertj.core.api.Assertions.assertThat;

import br.com.fluxocaixa.core.domain.services.GeradorDeSenha;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

class GeradorDeSenhaTest {

    @Test
    void geraSenhasLongasDiferentesESemCaracteresAmbiguos() {
        assertThat(Stream.generate(GeradorDeSenha::gerar).limit(10_000).collect(Collectors.toSet()))
                .hasSize(10_000)
                .allMatch(senha -> senha.matches("[A-HJ-NP-Za-hjkmnp-z2-9]{16}"));
    }
}
