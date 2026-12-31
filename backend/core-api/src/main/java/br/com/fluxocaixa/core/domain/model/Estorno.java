package br.com.fluxocaixa.core.domain.model;

import br.com.fluxocaixa.core.domain.exceptions.EstornoRecusadoException;
import br.com.fluxocaixa.core.domain.exceptions.RegraNegocioException;
import java.time.LocalDate;

/** Lançamento inverso, pelo valor total, contado no dia em que é feito. */
public record Estorno(Lancamento lancamento, String motivo) {

    private static final int MOTIVO_MAXIMO = 200;

    /**
     * @param originalEhEstorno um estorno não pode ser estornado
     * @param hoje dia corrente no fuso da empresa
     */
    public static Estorno de(Lancamento original, boolean originalEhEstorno, String motivo, LocalDate hoje) {
        String motivoLimpo = normalizarMotivo(motivo);
        if (originalEhEstorno) {
            throw new EstornoRecusadoException("Um estorno não pode ser estornado.");
        }
        if (original.status() == StatusLancamento.ESTORNADO) {
            throw new EstornoRecusadoException("O lançamento já foi estornado.");
        }
        return new Estorno(
                new Lancamento(original.tipo().inverso(), StatusLancamento.LIQUIDADO, original.valor(), hoje, null),
                motivoLimpo);
    }

    private static String normalizarMotivo(String motivo) {
        if (motivo == null || motivo.isBlank() || motivo.strip().length() > MOTIVO_MAXIMO) {
            throw new RegraNegocioException("motivo-invalido", "O motivo é obrigatório e deve ter até 200 caracteres.");
        }
        return motivo.strip();
    }
}
