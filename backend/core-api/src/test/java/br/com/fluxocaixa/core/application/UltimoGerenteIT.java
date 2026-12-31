package br.com.fluxocaixa.core.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.doReturn;
import static org.springframework.http.HttpMethod.POST;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import br.com.fluxocaixa.core.IdentidadeBase;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.RepeatedTest;
import org.junit.jupiter.api.Test;

class UltimoGerenteIT extends IdentidadeBase {

    @RepeatedTest(5)
    void doisGerentesQueSeDesabilitamAoMesmoTempoDeixamUmAtivo() throws Exception {
        UUID empresa = novaEmpresa();
        Conta um = gerente(empresa);
        Conta outro = gerente(empresa);
        CountDownLatch largada = new CountDownLatch(1);

        try (ExecutorService disputa = Executors.newFixedThreadPool(2)) {
            Future<Integer> a = disputa.submit(() -> desabilitar(um, outro, largada));
            Future<Integer> b = disputa.submit(() -> desabilitar(outro, um, largada));
            largada.countDown();
            List<Integer> respostas = List.of(a.get(), b.get());
            // Quem chega depois já não é Gerente ativo.
            assertThat(respostas).containsExactlyInAnyOrder(200, 403);
        }

        assertThat(provedor.listar(empresa, true, 0, 10)).hasSize(1);
    }

    /** O autor deixou de contar como outro Gerente ativo entre as duas conferências. */
    @Test
    void recusaQuandoNaoHaOutroGerenteAtivo() throws Exception {
        UUID empresa = novaEmpresa();
        Conta autor = gerente(empresa);
        Conta alvo = gerente(empresa);
        doReturn(false).when(provedor).existeOutroGerenteAtivo(empresa, alvo.id());

        mvc.perform(chamar(POST, "/v1/users/" + alvo.id() + "/disable", autor.token()))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.type").value("urn:fluxo-caixa:problema:ultimo-gerente"));
        assertThat(provedor.buscar(alvo.id()).orElseThrow().ativo()).isTrue();
    }

    @Test
    void outroGerenteSoContaSeForAtivoEDaMesmaEmpresa() {
        UUID empresa = novaEmpresa();
        Conta gerente = gerente(empresa);
        operador(empresa);
        gerente(EMPRESA_B);
        Conta desabilitado = gerente(empresa);
        provedor.alterarSituacao(desabilitado.id(), false);

        assertThat(provedor.existeOutroGerenteAtivo(empresa, gerente.id())).isFalse();
        assertThat(provedor.existeOutroGerenteAtivo(empresa, desabilitado.id())).isTrue();
    }

    private int desabilitar(Conta autor, Conta alvo, CountDownLatch largada) throws Exception {
        largada.await();
        return mvc.perform(chamar(POST, "/v1/users/" + alvo.id() + "/disable", autor.token()))
                .andReturn().getResponse().getStatus();
    }
}
