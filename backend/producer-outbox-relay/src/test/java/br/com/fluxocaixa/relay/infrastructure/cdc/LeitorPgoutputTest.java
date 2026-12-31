package br.com.fluxocaixa.relay.infrastructure.cdc;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class LeitorPgoutputTest {

    @Test
    void leOIdIncluido() {
        UUID id = UUID.randomUUID();
        assertThat(LeitorPgoutput.idIncluido(inclusao(1, id.toString()))).contains(id);
    }

    @Test
    void ignoraInicioFimEDescricaoDaTabela() {
        for (char tipo : new char[] {'B', 'C', 'R'}) {
            assertThat(LeitorPgoutput.idIncluido(ByteBuffer.wrap(new byte[] {(byte) tipo, 0, 0}))).isEmpty();
        }
    }

    @Test
    void recusaPublicacaoComOutrasColunas() {
        assertThatThrownBy(() -> LeitorPgoutput.idIncluido(inclusao(2, UUID.randomUUID().toString())))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("outbox_cdc");
    }

    private static ByteBuffer inclusao(int colunas, String texto) {
        byte[] bytes = texto.getBytes(StandardCharsets.US_ASCII);
        return ByteBuffer.allocate(64).put((byte) 'I').putInt(1).put((byte) 'N').putShort((short) colunas)
                .put((byte) 't').putInt(bytes.length).put(bytes).flip();
    }
}
