package br.com.fluxocaixa.core.application.dto;

import static org.assertj.core.api.Assertions.assertThat;

import br.com.fluxocaixa.core.domain.model.PerfilAcesso;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** O texto destes objetos pode chegar ao log: não traz senha, nome nem e-mail. */
class DadosPessoaisTest {

    @Test
    void textoNaoTrazSenhaNomeNemEmail() {
        UUID id = UUID.randomUUID();
        Usuario usuario = new Usuario(id, UUID.randomUUID(), "Maria Souza", "maria", "maria@exemplo.com",
                PerfilAcesso.OPERADOR, true, true);

        assertThat(usuario).hasToString("Usuario[" + id + "]");
        assertThat(new SenhaGerada(usuario, "s3nh4", Instant.EPOCH)).hasToString("SenhaGerada[Usuario[" + id + "]]");
        assertThat(new ComandoCadastro("Maria Souza", "maria", "maria@exemplo.com", PerfilAcesso.GERENTE))
                .hasToString("ComandoCadastro[GERENTE]");
    }
}
