package br.com.fluxocaixa.relay.infrastructure.cdc;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.Optional;
import java.util.UUID;

/**
 * Lê o protocolo pgoutput (versão 1). A publicação só envia inclusões e só a coluna id; as demais
 * mensagens (início, fim e descrição da tabela) são ignoradas.
 */
final class LeitorPgoutput {

    private LeitorPgoutput() {}

    static Optional<UUID> idIncluido(ByteBuffer mensagem) {
        if (mensagem.get() != 'I') {
            return Optional.empty();
        }
        mensagem.getInt(); // tabela
        byte linha = mensagem.get();
        short colunas = mensagem.getShort();
        byte formato = mensagem.get();
        if (linha != 'N' || colunas != 1 || formato != 't') {
            throw new IllegalStateException("A publicação outbox_cdc deve conter somente a coluna id");
        }
        byte[] texto = new byte[mensagem.getInt()];
        mensagem.get(texto);
        return Optional.of(UUID.fromString(new String(texto, StandardCharsets.US_ASCII)));
    }
}
