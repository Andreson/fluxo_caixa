package br.com.fluxocaixa.core.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;

import br.com.fluxocaixa.core.IdentidadeBase;
import br.com.fluxocaixa.core.application.dto.UsuarioAutenticado;
import br.com.fluxocaixa.core.application.exceptions.ProvedorIndisponivelException;
import br.com.fluxocaixa.core.application.usecases.GerarSenhaProvisoria;
import br.com.fluxocaixa.core.application.usecases.VencerSenhasProvisorias;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

class VencerSenhasIT extends IdentidadeBase {

    @Autowired
    private VencerSenhasProvisorias vencer;

    @Autowired
    private GerarSenhaProvisoria gerar;

    @BeforeEach
    void semPendenciasDeOutrosTestes() {
        banco().sql("UPDATE senha_provisoria SET situacao = 'SUBSTITUIDA' WHERE situacao = 'PENDENTE'").update();
    }

    @Test
    void venceEm72HorasSeNaoFoiTrocada() {
        Conta alvo = operador(EMPRESA_A);
        String senha = gerar(alvo);

        avancar(Duration.ofHours(71));
        assertThat(vencer.processarProxima()).isFalse();
        assertThat(entrar(alvo.usuario(), senha).body()).contains("Account is not fully set up");

        // A última execução antes do prazo já a troca.
        avancar(Duration.ofHours(72).minus(VencerSenhasProvisorias.INTERVALO));
        assertThat(vencer.processarProxima()).isTrue();
        assertThat(vencer.processarProxima()).isFalse();
        assertThat(entrar(alvo.usuario(), senha).body()).contains("Invalid user credentials");
        assertThat(situacaoDaSenha(alvo.id())).isEqualTo("EXPIRADA");
        assertThat(auditoria(alvo.id())).endsWith("SENHA_EXPIRADA");
    }

    @Test
    void naoMexeNaSenhaQueOUsuarioJaCriou() {
        Conta alvo = operador(EMPRESA_A);
        gerar(alvo);
        criarSenhaPropria(alvo.id(), "MinhaSenha2345");

        avancar(Duration.ofHours(73));
        assertThat(vencer.processarProxima()).isTrue();

        assertThat(entrar(alvo.usuario(), "MinhaSenha2345").statusCode()).isEqualTo(200);
        assertThat(situacaoDaSenha(alvo.id())).isEqualTo("USADA");
    }

    @Test
    void falhaDoProvedorMantemAPendencia() {
        Conta alvo = operador(EMPRESA_A);
        gerar(alvo);
        avancar(Duration.ofHours(73));
        doThrow(new ProvedorIndisponivelException()).doCallRealMethod()
                .when(provedor).definirSenhaProvisoria(any(), any());

        assertThatThrownBy(vencer::processarProxima).isInstanceOf(ProvedorIndisponivelException.class);
        assertThat(situacaoDaSenha(alvo.id())).isEqualTo("PENDENTE");
        assertThat(vencer.processarProxima()).isTrue();
        assertThat(situacaoDaSenha(alvo.id())).isEqualTo("EXPIRADA");
    }

    @Test
    void duasInstanciasTratamCadaSenhaUmaSoVez() throws Exception {
        List<Conta> alvos = Stream.generate(() -> operador(EMPRESA_A)).limit(6).toList();
        alvos.forEach(this::gerar);
        avancar(Duration.ofHours(73));

        try (ExecutorService instancias = Executors.newFixedThreadPool(2)) {
            Callable<Integer> esvaziar = () -> {
                int total = 0;
                while (vencer.processarProxima()) {
                    total++;
                }
                return total;
            };
            Future<Integer> a = instancias.submit(esvaziar);
            Future<Integer> b = instancias.submit(esvaziar);
            assertThat(a.get() + b.get()).isEqualTo(6);
        }
        for (Conta alvo : alvos) {
            assertThat(auditoria(alvo.id())).containsOnlyOnce("SENHA_EXPIRADA");
        }
    }

    private String gerar(Conta alvo) {
        Conta autor = gerente(EMPRESA_A);
        return gerar.executar(new UsuarioAutenticado(EMPRESA_A, autor.usuario(), true, autor.id()), alvo.id()).senha();
    }

    private void avancar(Duration tempo) {
        doReturn(Instant.now().plus(tempo)).when(relogio).instant();
    }
}
