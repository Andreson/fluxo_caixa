package br.com.fluxocaixa.core.application.usecases;

import br.com.fluxocaixa.core.application.dto.ResultadoRegistro;
import br.com.fluxocaixa.core.application.exceptions.ChaveReutilizadaException;
import br.com.fluxocaixa.core.infrastructure.persistence.repositories.LancamentoRepository;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Optional;
import java.util.UUID;
import org.springframework.stereotype.Component;

/** Regra comum a registro e estorno (D7): mesma chave e mesmos dados devolvem o original. */
@Component
class Idempotencia {

    private final LancamentoRepository lancamentos;

    Idempotencia(LancamentoRepository lancamentos) {
        this.lancamentos = lancamentos;
    }

    Optional<ResultadoRegistro> buscarRepetido(UUID empresaId, String chave, String hash) {
        return lancamentos.findByEmpresaIdAndChaveIdempotencia(empresaId, chave).map(existente -> {
            if (!existente.getHashRequisicao().equals(hash)) {
                throw new ChaveReutilizadaException();
            }
            return new ResultadoRegistro(existente, false);
        });
    }

    /** O texto livre deve ser a última parte, para que a representação não seja ambígua. */
    static String hash(String... partes) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(String.join("|", partes).getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
