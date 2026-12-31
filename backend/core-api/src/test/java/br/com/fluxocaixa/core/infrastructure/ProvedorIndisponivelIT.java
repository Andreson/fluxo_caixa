package br.com.fluxocaixa.core.infrastructure;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import br.com.fluxocaixa.core.IntegracaoBase;
import java.io.IOException;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.Test;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/** O provedor aceita a conexão e nunca responde, o pior caso para o isolamento (FR-016). */
class ProvedorIndisponivelIT extends IntegracaoBase {

    private static final List<Socket> ABERTAS = new ArrayList<>();
    private static final ServerSocket MUDO = abrir();

    private static ServerSocket abrir() {
        try {
            ServerSocket servidor = new ServerSocket(0, 50, InetAddress.getLoopbackAddress());
            Thread.ofVirtual().start(() -> {
                try {
                    while (true) {
                        ABERTAS.add(servidor.accept());
                    }
                } catch (IOException e) {
                    // Fim dos testes.
                }
            });
            return servidor;
        } catch (IOException e) {
            throw new ExceptionInInitializerError(e);
        }
    }

    @DynamicPropertySource
    static void identidade(DynamicPropertyRegistry p) {
        p.add("app.identidade.admin-url", () -> "http://127.0.0.1:" + MUDO.getLocalPort() + "/admin/realms/fluxo-caixa");
    }

    @Test
    void provedorMudoResponde503EmPoucosSegundosENaoSeguraOsLancamentos() throws Exception {
        String gerente = assinar(CHAVE, c -> c.subject(UUID.randomUUID().toString()).claim("roles", List.of("GERENTE")));
        int pedidos = 12; // mais do que as 10 conexões do banco
        try (ExecutorService fila = Executors.newVirtualThreadPerTaskExecutor()) {
            long inicio = System.nanoTime();
            List<Future<?>> respostas = new ArrayList<>();
            for (int i = 0; i < pedidos; i++) {
                respostas.add(fila.submit(() -> mvc.perform(get("/v1/users").header("Authorization", "Bearer " + gerente))
                        .andExpect(status().isServiceUnavailable())
                        .andExpect(jsonPath("$.type").value("urn:fluxo-caixa:problema:gestao-indisponivel"))));
            }
            long antesDoRegistro = System.nanoTime();
            mvc.perform(registrar(operadorA(), novaChave(), corpo("10.00", CATEGORIA_A))).andExpect(status().isCreated());
            assertThat(Duration.ofNanos(System.nanoTime() - antesDoRegistro)).isLessThan(Duration.ofSeconds(1));

            for (Future<?> resposta : respostas) {
                resposta.get();
            }
            // Até 2 s na fila e 2 s na chamada: as operações em andamento não podem esperar uma pela outra.
            assertThat(Duration.ofNanos(System.nanoTime() - inicio)).isLessThan(Duration.ofSeconds(5));
        }
    }
}
